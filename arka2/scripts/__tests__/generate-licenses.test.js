const fs = require('fs');

const {build, TARGET} = require('../generate-licenses');

describe('bundled licenses', () => {
  const data = JSON.parse(fs.readFileSync(TARGET, 'utf8'));

  it('are up to date with the installed dependencies', () => {
    expect(build() === fs.readFileSync(TARGET, 'utf8')).toBe(true);
  });

  it('name a license for every package, and none under the GPL', () => {
    for (const entry of data.packages) {
      expect(entry.license).toBeTruthy();
      expect(entry.license).not.toMatch(/GPL/);
    }
  });
});
