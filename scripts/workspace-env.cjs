const path = require('node:path');
const fs = require('node:fs');
const root = path.resolve(__dirname, '..');
function workspaceEnv() {
  const dirs = {
    npm_config_cache: '.cache/npm', ELECTRON_CACHE: '.cache/electron', electron_config_cache: '.cache/electron',
    ELECTRON_BUILDER_CACHE: '.cache/electron-builder', TMPDIR: '.tmp',
    TMP: '.tmp', TEMP: '.tmp', FILM_EDGE_WORKSPACE: '.',
  };
  const env = { ...process.env };
  env.npm_config_update_notifier = 'false';
  for (const [key, relative] of Object.entries(dirs)) {
    env[key] = path.join(root, relative);
    fs.mkdirSync(env[key], { recursive: true });
  }
  return env;
}
module.exports = { root, workspaceEnv };
