const {root,workspaceEnv}=require('./workspace-env.cjs');
Object.assign(process.env,workspaceEnv(),{FILM_EDGE_NATIVE_REQUIRED:'1'});
const fs=require('node:fs/promises');
const path=require('node:path');
const sharp=require('sharp');
const {readImage,preview,exportImage}=require('../src/images.cjs');
const native=require('../src/native-material.cjs');
(async()=>{
  const record=await readImage(path.join(root,'assets/demo-street.jpg'),'native-demo',true),directory=path.join(root,'test-output/native');await fs.mkdir(directory,{recursive:true});
  const outputs=[];
  for(const settings of [{stockId:'kodak_portra_400',format:'135'},{stockId:'fujifilm_velvia_100',format:'135'},{stockId:'kodak_gold_200',format:'120_6x7'}]){
    const result=await exportImage(record,{...settings,exportFormat:'png',longEdge:1400,exportSuffix:'_'+settings.stockId},directory);
    if(result.materialEngine!=='spektralab-metal')throw new Error('Native renderer was not used');outputs.push(result);
  }
  const start=performance.now(),a=await preview(record,{zoom:1}),first=performance.now()-start;
  const secondStart=performance.now(),b=await preview(record,{zoom:1.5,cropX:.2}),cached=performance.now()-secondStart;
  if(a.materialEngine!=='spektralab-metal'||b.materialEngine!=='spektralab-metal')throw new Error('Native preview missing');
  const info=native.getInfo();if(!info.home.startsWith(root)||!info.cache.startsWith(root))throw new Error('Native worker home/cache escaped workspace: '+JSON.stringify(info));
  const report={engine:'spektralab-metal',...info,outputs,previewMilliseconds:first,cachedPreviewMilliseconds:cached};
  await fs.writeFile(path.join(directory,'report.json'),JSON.stringify(report,null,2));console.log(JSON.stringify(report,null,2));
  const output=outputs[0],meta=await sharp(output.file).metadata();const region={left:0,top:Math.round(meta.height*.12),width:Math.round(meta.width*.22),height:Math.round(meta.height*.56)};await sharp(output.file).extract(region).resize({width:700}).png().toFile(path.join(directory,'edge-detail.png'));
})().catch(e=>{console.error(e);process.exitCode=1;}).finally(()=>native.dispose());
