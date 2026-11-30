const {settings:normalize}=require('./settings.cjs');
class BatchExporter {
  constructor(exportImage){this.exportImage=exportImage;this.running=false;this.cancelRequested=false;}
  cancel(){this.cancelRequested=true;}
  async run(jobs,resolveRecord,directory,onProgress=()=>{}) {
    if(this.running)throw new Error('已有导出任务正在运行');
    if(!Array.isArray(jobs)||!jobs.length||jobs.length>5000)throw new Error('请先选择要导出的照片');
    // Resolve and copy the entire queue before the first asynchronous step.
    // Selection changes and later edits cannot leak into another frame.
    const snapshot=jobs.map(j=>{const record=resolveRecord(j.id);if(!record)throw new Error('有照片已被移除，请重新选择');return{record:{...record},settings:normalize(j.settings)};});
    this.running=true;this.cancelRequested=false;const completed=[],errors=[];
    try {
      for(let i=0;i<snapshot.length;i++) {
        if(this.cancelRequested)break;const job=snapshot[i];
        onProgress({done:i,total:snapshot.length,name:job.record.name});
        try{completed.push(await this.exportImage(job.record,job.settings,directory));}catch(e){errors.push({name:job.record.name,message:e.message});}
        onProgress({done:i+1,total:snapshot.length,name:job.record.name});
      }
      return{completed,errors,cancelled:this.cancelRequested,outputDir:directory};
    }finally{this.running=false;}
  }
}
module.exports={BatchExporter};
