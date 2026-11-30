const {spawn}=require('node:child_process');
const path=require('node:path');
const {root,workspaceEnv}=require('./workspace-env.cjs');
const platform=process.argv[2]||process.platform,arch=process.argv[3]||process.arch;
const folder=process.argv[4]?path.resolve(process.argv[4]):path.join(root,'dist',`Film Edge-${platform}-${arch}`);
const binary=platform==='darwin'?path.join(folder,'Film Edge.app/Contents/MacOS/Film Edge'):path.join(folder,'Film Edge.exe');
const env=workspaceEnv();delete env.ELECTRON_RUN_AS_NODE;delete env.FILM_EDGE_WORKSPACE;
const child=spawn(binary,['--verify-build'],{cwd:folder,env,stdio:'inherit'});
child.on('error',e=>{console.error(e);process.exit(1);});child.on('exit',(code,signal)=>{if(signal)console.error(signal);process.exit(code??1);});
