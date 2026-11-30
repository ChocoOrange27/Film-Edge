const {spawnSync}=require('node:child_process');
const fs=require('node:fs');
const path=require('node:path');
const {root,workspaceEnv}=require('./workspace-env.cjs');
const files=fs.readdirSync(path.join(root,'tests')).filter(n=>n.endsWith('.test.cjs')).map(n=>path.join('tests',n));
const result=spawnSync(process.execPath,['--test',...files],{cwd:root,env:workspaceEnv(),stdio:'inherit'});if(result.error)console.error(result.error);if(result.signal)console.error('Test runner terminated:',result.signal);process.exit(result.status??1);
