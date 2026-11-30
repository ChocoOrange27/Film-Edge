const fs=require('node:fs');
const path=require('node:path');
function resolveWorkspace({explicit,packaged,execPath,sourceRoot,installHint,platform=process.platform}){
  if(explicit)return path.resolve(explicit);
  if(packaged&&platform==='win32')return path.dirname(execPath);
  let cursor=packaged?path.dirname(execPath):path.resolve(sourceRoot);
  for(let i=0;i<9;i++){
    if(fs.existsSync(path.join(cursor,'film-edge.workspace.json')))return cursor;
    const parent=path.dirname(cursor);if(parent===cursor)break;cursor=parent;
  }
  if(packaged&&installHint&&fs.existsSync(installHint)){
    const hint=JSON.parse(fs.readFileSync(installHint,'utf8'));
    if(typeof hint.workspace==='string'&&path.isAbsolute(hint.workspace)&&fs.existsSync(path.join(hint.workspace,'film-edge.workspace.json')))return path.resolve(hint.workspace);
    throw new Error(`找不到外置工作区，请连接对应磁盘后重新打开。\n\n${hint.workspace||'安装记录无效'}`);
  }
  return packaged?(platform==='darwin'?path.resolve(path.dirname(execPath),'../../..'):path.dirname(execPath)):path.resolve(sourceRoot);
}
module.exports={resolveWorkspace};
