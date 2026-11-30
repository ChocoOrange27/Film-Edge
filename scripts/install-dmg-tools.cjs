const path=require('node:path');
const {spawnSync}=require('node:child_process');
const {root,workspaceEnv}=require('./workspace-env.cjs');
const env={...workspaceEnv(),PYTHONDONTWRITEBYTECODE:'1',PIP_DISABLE_PIP_VERSION_CHECK:'1'};
const result=spawnSync('python3',['-m','pip','install','--target',path.join(root,'.cache/dmg-python'),'--cache-dir',path.join(root,'.cache/pip'),'--no-compile','--disable-pip-version-check','--no-warn-script-location','ds-store==1.3.1','mac-alias==2.2.2'],{cwd:root,env,stdio:'inherit'});
if(result.error)console.error(result.error);process.exit(result.status??1);
