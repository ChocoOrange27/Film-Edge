const { spawn } = require('node:child_process');
const { root, workspaceEnv } = require('./workspace-env.cjs');
const env = workspaceEnv();
delete env.ELECTRON_RUN_AS_NODE;
Object.assign(process.env, env);
delete process.env.ELECTRON_RUN_AS_NODE;
const child = spawn(require('electron'), [root, ...process.argv.slice(2)], { cwd: root, env, stdio: 'inherit' });
child.on('error', error => { console.error(error); process.exit(1); });
child.on('exit', (code, signal) => { if (signal) console.error('Electron terminated:', signal); process.exit(code ?? 1); });
