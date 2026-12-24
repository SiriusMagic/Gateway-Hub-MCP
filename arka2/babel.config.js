module.exports = function (api) {
  api.cache(true);

  return {
    presets: ['module:@react-native/babel-preset'],
    plugins: [
      ['@babel/plugin-proposal-decorators', {legacy: true}],
      '@babel/plugin-transform-export-namespace-from', //Zod 4 uses modern JavaScript syntax (export * as) that needs to be transformed by Babel
      // 'react-native-reanimated/plugin', // this is not needed in 4.x
      'react-native-worklets/plugin', // must stay last
    ],
    overrides: [
      {
        // Legacy decorators need the class-fields transform, which the Hermes V1 preset skips.
        test: /[/\\]src[/\\]database[/\\]models[/\\]/,
        plugins: [['@babel/plugin-transform-class-properties', {loose: true}]],
      },
    ],
  };
};
