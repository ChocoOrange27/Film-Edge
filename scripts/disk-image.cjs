const {spawnSync}=require('node:child_process');
function attachImage(file,{readOnly=false,env,cwd}={}){
  const args=['attach',file,'-nobrowse','-noautoopen','-plist'];if(readOnly)args.push('-readonly');
  const result=spawnSync('/usr/bin/hdiutil',args,{env,cwd,encoding:'utf8',stdio:['ignore','pipe','inherit']});
  if(result.error)throw result.error;if(result.status!==0)throw new Error(`Cannot attach disk image (${result.status})`);
  const points=[...result.stdout.matchAll(/<key>mount-point<\/key>\s*<string>([^<]+)<\/string>/g)].map(m=>m[1]);
  if(points.length!==1)throw new Error('Expected exactly one mounted installer volume');
  // macOS refuses custom mountpoints on volumes with ownership disabled.
  // /Volumes is only the mounted view; the backing image remains external.
  return points[0];
}
module.exports={attachImage};
