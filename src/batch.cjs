const {settings:normalize}=require('./settings.cjs');
class BatchExporter {
  constructor(exportImage,{parallel=1,canOverlap=()=>true}={}){
    this.exportImage=exportImage;
    this.parallel=parallel;
    this.canOverlap=canOverlap;
    this.running=false;
    this.cancelRequested=false;
  }
  cancel(){this.cancelRequested=true;}
  async run(jobs,resolveRecord,directory,onProgress=()=>{}) {
    if(this.running)throw new Error('已有导出任务正在运行');
    if(!Array.isArray(jobs)||!jobs.length||jobs.length>5000)throw new Error('请先选择要导出的照片');
    // Resolve and copy the entire queue before the first asynchronous step.
    // Selection changes and later edits cannot leak into another frame.
    const snapshot=jobs.map(j=>{const record=resolveRecord(j.id);if(!record)throw new Error('有照片已被移除，请重新选择');return{record:{...record},settings:normalize(j.settings)};});
    this.running=true;this.cancelRequested=false;
    const completed=[],errors=[],active=new Set();
    let done=0;
    const progress=name=>onProgress({done,total:snapshot.length,name});
    const exportOne=async(job,index)=>{
      progress(job.record.name);
      try{
        completed[index]=await this.exportImage(job.record,job.settings,directory);
      }catch(error){
        errors[index]={name:job.record.name,message:error.message};
      }
      done++;
      progress(job.record.name);
    };
    try {
      for(let i=0;i<snapshot.length&&!this.cancelRequested;i++) {
        const job=snapshot[i];
        const overlap=this.parallel>1&&this.canOverlap(job.record,job.settings);
        if(!overlap)await Promise.all(active);
        else if(active.size>=this.parallel)await Promise.race(active);
        if(this.cancelRequested)break;

        const task=exportOne(job,i).finally(()=>active.delete(task));
        active.add(task);
        if(!overlap)await task;
      }
      await Promise.all(active);
      return{completed:completed.filter(Boolean),errors:errors.filter(Boolean),cancelled:this.cancelRequested,outputDir:directory};
    }finally{
      await Promise.allSettled(active);
      this.running=false;
    }
  }
}
module.exports={BatchExporter};
