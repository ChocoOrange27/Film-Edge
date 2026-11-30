const { spawnSync } = require('node:child_process');
const { root, workspaceEnv } = require('./workspace-env.cjs');
const env = workspaceEnv();
Object.assign(process.env, env);
for (const args of [
  ['install', '--save-exact', 'sharp', 'opentype.js', '@fontsource/arimo'],
  ['install', '--save-dev', '--save-exact', 'electron', '@electron/packager'],
]) {
  const result = spawnSync(process.platform === 'win32' ? 'npm.cmd' : 'npm', args, { cwd: root, env, stdio: 'inherit', shell: process.platform === 'win32' });
  if (result.status !== 0) process.exit(result.status || 1);
}
const binary = require('electron');
console.log('Electron runtime:', binary);
