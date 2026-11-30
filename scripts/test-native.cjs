const {spawnSync}=require('node:child_process');
const {root,workspaceEnv}=require('./workspace-env.cjs');
const result=spawnSync(process.execPath,['--test','tests/images.test.cjs'],{cwd:root,env:{...workspaceEnv(),FILM_EDGE_NATIVE_REQUIRED:'1'},stdio:'inherit'});
if(result.signal)console.error(result.signal);process.exit(result.status??1);
