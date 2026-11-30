const {root,workspaceEnv}=require('./workspace-env.cjs');
const path=require('node:path');
const fs=require('node:fs');
const {spawnSync}=require('node:child_process');
const arch=process.argv[2]||process.arch;
if(process.platform==='win32'&&arch==='x64'){require('./build-native-windows.cjs').buildWindows(arch);process.exit(0);}
if(process.platform!=='darwin'){console.log('This platform uses the shared SVG material renderer.');process.exit(0);}
const env=workspaceEnv(),bin=path.join(root,'assets/bin'),shaders=path.join(root,'assets/shaders');
fs.mkdirSync(bin,{recursive:true});fs.mkdirSync(shaders,{recursive:true});
fs.copyFileSync(path.join(root,'native/surface.metal'),path.join(shaders,'surface.metal'));
const result=spawnSync('swiftc',['-O','-target',`${arch==='x64'?'x86_64':arch}-apple-macosx13.0`,'-module-cache-path',path.join(root,'.cache/swift-module'),path.join(root,'native/FilmEdgeRenderer.swift'),'-o',path.join(bin,'FilmEdgeRenderer')],{cwd:root,env,stdio:'inherit'});
if(result.status!==0)process.exit(result.status??1);
console.log('Built native Metal/CoreText material worker in assets/bin.');
