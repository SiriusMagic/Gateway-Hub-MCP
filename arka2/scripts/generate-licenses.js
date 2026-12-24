#!/usr/bin/env node
/**
 * Writes src/assets/licenses/packages.json, the list the Licenses sheet shows:
 * every package reachable from `dependencies` with the license text it ships,
 * plus the native software and fonts of scripts/native-licenses.json.
 * Texts are stored once and referenced by index.
 *
 * `--check` fails when the committed file is out of date.
 */
const fs = require('fs');
const path = require('path');

const ROOT = path.join(__dirname, '..');
const TARGET = path.join(ROOT, 'src/assets/licenses/packages.json');

// Build tools react-native pulls in: they run on the computer, not in the APK.
const BUILD_TOOLS =
  /^(metro($|-)|@babel\/(?!runtime)|babel-|hermes-(compiler|parser|estree)|@react-native\/(codegen|community-cli-plugin|dev-middleware|debugger-|gradle-plugin|babel-|metro-)|jest-|@jest\/|@types\/|react-devtools-core|ws$|yargs)/;

const readJson = file => JSON.parse(fs.readFileSync(file, 'utf8'));

function locate(name, from) {
  for (let dir = from; ; dir = path.dirname(dir)) {
    const candidate = path.join(dir, 'node_modules', name);
    if (fs.existsSync(path.join(candidate, 'package.json'))) {
      return candidate;
    }
    if (dir === ROOT || dir === path.dirname(dir)) {
      return null;
    }
  }
}

function licenseText(dir) {
  const file = fs
    .readdirSync(dir)
    .filter(f => /^(licen[cs]e|copying)([.-]|$)/i.test(f))
    .sort()[0];
  return file ? fs.readFileSync(path.join(dir, file), 'utf8').trim() : null;
}

/** For packages that declare MIT but ship no license file. */
function mitFallback(pkg) {
  if (declared(pkg) !== 'MIT') {
    return null;
  }
  const {author} = pkg;
  const holder =
    (typeof author === 'string' ? author : author?.name) ??
    `the ${pkg.name} authors`;
  const [, ...terms] = fs
    .readFileSync(path.join(ROOT, 'LICENSE-POCKETPAL'), 'utf8')
    .trim()
    .split(/^Copyright .*$/m);
  return `MIT License\n\nCopyright (c) ${holder}${terms.join('')}`;
}

function declared(pkg) {
  const l = pkg.license ?? pkg.licenses?.[0];
  return typeof l === 'string' ? l : (l?.type ?? null);
}

function collect() {
  const found = new Map();
  const queue = Object.keys(
    readJson(path.join(ROOT, 'package.json')).dependencies,
  ).map(name => [name, ROOT, true]);
  while (queue.length) {
    const [name, from, required] = queue.pop();
    if (BUILD_TOOLS.test(name)) {
      continue;
    }
    const dir = locate(name, from);
    if (!dir) {
      if (required) {
        throw new Error(`${name} is not installed (needed by ${from})`);
      }
      continue;
    }
    if (found.has(dir)) {
      continue;
    }
    const pkg = readJson(path.join(dir, 'package.json'));
    found.set(dir, {
      name,
      version: pkg.version,
      license: declared(pkg),
      text: licenseText(dir) ?? mitFallback(pkg),
    });
    for (const dep of Object.keys(pkg.dependencies ?? {})) {
      queue.push([dep, dir, true]);
    }
    for (const dep of Object.keys(pkg.optionalDependencies ?? {})) {
      queue.push([dep, dir, false]);
    }
  }
  return [...found.values()];
}

function build() {
  const native = readJson(path.join(__dirname, 'native-licenses.json'));
  const entries = [
    ...collect().filter(e => !native.some(n => n.name === e.name)),
    ...native.map(({file, ...entry}) => ({
      ...entry,
      text: file ? fs.readFileSync(path.join(ROOT, file), 'utf8').trim() : null,
    })),
  ];
  const unknown = entries.filter(e => !e.license && !e.text);
  if (unknown.length) {
    throw new Error(`No license: ${unknown.map(e => e.name).join(', ')}`);
  }
  const texts = [];
  const seen = new Set();
  const packages = entries
    .sort(
      (a, b) =>
        (a.name < b.name ? -1 : a.name > b.name ? 1 : 0) ||
        (String(a.version) < String(b.version) ? -1 : 1),
    )
    .filter(e => {
      const key = `${e.name}@${e.version}`;
      return !seen.has(key) && seen.add(key);
    })
    .map(({name, version, license, text}) => {
      let index = -1;
      if (text) {
        index = texts.indexOf(text);
        if (index < 0) {
          index = texts.push(text) - 1;
        }
      }
      return {name, version, license: license ?? 'See text', text: index};
    });
  const app = fs
    .readFileSync(path.join(ROOT, 'LICENSE-POCKETPAL'), 'utf8')
    .trim();
  return JSON.stringify({pocketpal: app, packages, texts}, null, 1) + '\n';
}

if (require.main === module) {
  const next = build();
  if (process.argv.includes('--check')) {
    if (fs.readFileSync(TARGET, 'utf8') !== next) {
      console.error('packages.json is out of date: yarn licenses:generate');
      process.exit(1);
    }
  } else {
    fs.writeFileSync(TARGET, next);
    const {packages, texts} = JSON.parse(next);
    console.log(`${packages.length} packages, ${texts.length} texts`);
  }
}

module.exports = {build, TARGET};
