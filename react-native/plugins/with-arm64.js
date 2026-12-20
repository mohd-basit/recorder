// whisper.cpp is built for 64-bit ARM phones only (like the Java app), so the app ships that one
// architecture too: smaller download, faster builds, and no phone gets an app without its speech engine.
const { withGradleProperties } = require('expo/config-plugins');

module.exports = function withArm64(config) {
  return withGradleProperties(config, (c) => {
    c.modResults = c.modResults.filter((p) => !(p.type === 'property' && p.key === 'reactNativeArchitectures'));
    c.modResults.push({ type: 'property', key: 'reactNativeArchitectures', value: 'arm64-v8a' });
    return c;
  });
};
