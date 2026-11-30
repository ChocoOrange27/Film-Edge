// Exercise the real window/preload/IPC and file exporter in an isolated workspace.
// Only the OS folder-picker result and Finder launch are substituted.
const fs=require('node:fs/promises');
const path=require('node:path');
const assert=require('node:assert/strict');
const {root,workspaceEnv}=require('./workspace-env.cjs');
const qa=path.join(root,'.tmp/output-directory-qa'),reportDir=path.join(root,'test-output/output-directory');
const folderA=path.join(qa,'照片导出 A'),folderB=path.join(qa,'照片导出 B');
if(!process.versions.electron){
  const {spawnSync}=require('node:child_process');
  (async()=>{
    await fs.rm(qa,{recursive:true,force:true});await fs.mkdir(qa,{recursive:true});await fs.mkdir(reportDir,{recursive:true});
    const env=workspaceEnv();delete env.ELECTRON_RUN_AS_NODE;env.FILM_EDGE_WORKSPACE=qa;env.FILM_EDGE_NATIVE_REQUIRED='1';
    for(const stage of ['select-and-export','restart']){
      const result=spawnSync(require('electron'),[__filename,stage],{cwd:root,env,stdio:'inherit',timeout:45000});
      if(result.error)throw result.error;if(result.status!==0)throw new Error(`Application check failed: ${stage} (${result.status})`);
    }
  })().catch(e=>{console.error(e);process.exit(1);});
}else{
  const {app,BrowserWindow,dialog,shell}=require('electron');
  const stage=process.argv[2],choices=[],pickerOptions=[],opened=[];
  dialog.showOpenDialog=async(_window,options)=>{pickerOptions.push(options);const choice=choices.shift();assert.ok(choice,'Unexpected folder picker');return choice;};
  shell.openPath=async directory=>{opened.push(directory);return '';};
  const images=require('../src/images.cjs'),exportImage=images.exportImage;
  images.exportImage=async(...args)=>{await new Promise(resolve=>setTimeout(resolve,120));return exportImage(...args);};
  require('../app/main.cjs');
  const deadline=Date.now()+35000;
  const wait=async predicate=>{while(!await predicate()){if(Date.now()>deadline)throw new Error('Application check timed out');await new Promise(resolve=>setTimeout(resolve,20));}};
  app.on('browser-window-created',(_event,window)=>{
    window.webContents.once('did-finish-load',()=>run(window).catch(e=>{console.error(e);app.exit(1);}));
  });
  async function run(window){
    const js=async code=>{try{return await window.webContents.executeJavaScript(code);}catch(e){throw new Error(`${code.slice(0,100)}: ${e.message}`);}};
    await wait(()=>js("!!document.getElementById('preview').querySelector('[data-fe-photo]') && document.getElementById('previewBusy').hidden"));
    assert.equal(BrowserWindow.getAllWindows().length,1);
    const displayed=()=>js("document.getElementById('outputPath').textContent");
    const pick=async(directory)=>{
      choices.push(directory?{canceled:false,filePaths:[directory]}:{canceled:true,filePaths:[]});
      await js("document.getElementById('chooseOutput').click()");
      await wait(()=>js("!document.getElementById('chooseOutput').disabled"));
    };
    if(stage==='select-and-export'){
      await fs.mkdir(folderA,{recursive:true});await fs.mkdir(folderB,{recursive:true});
      const original=await displayed();await pick(null);assert.equal(await displayed(),original);
      await pick(folderA);assert.equal(await displayed(),folderA);
      assert.deepEqual(pickerOptions.at(-1).properties,['openDirectory','createDirectory']);
      assert.equal(pickerOptions.at(-1).defaultPath,original);
      await js("window.qaProgress=0;window.filmEdge.onProgress(()=>window.qaProgress++);void 0;");
      const jobs=[{id:'demo',settings:{longEdge:900,exportFormat:'jpeg'}},{id:'demo',settings:{longEdge:900,exportFormat:'png'}}];
      const running=js(`window.filmEdge.export(${JSON.stringify(jobs)})`);
      await wait(()=>js('window.qaProgress>0'));
      const blocked=await js("window.filmEdge.chooseOutput().then(()=>'',e=>e.message)");assert.match(blocked,/导出完成/);
      const batch=await running;assert.equal(batch.completed.length,2);assert.equal(batch.errors.length,0);assert.equal(batch.outputDir,folderA);
      for(const output of batch.completed){assert.equal(path.dirname(output.file),folderA);assert.ok((await fs.stat(output.file)).size>0);assert.equal(output.materialEngine,'spektralab-metal');}
      await pick(folderB);assert.equal(await displayed(),folderB);assert.equal(pickerOptions.at(-1).defaultPath,folderA);
      await js('window.filmEdge.openExports(true)');await js('window.filmEdge.openExports()');assert.deepEqual(opened,[folderA,folderB]);
      await js("const quality=document.getElementById('quality');quality.value='90';quality.dispatchEvent(new Event('input'));const edge=document.getElementById('longEdge');edge.value='1080';edge.dispatchEvent(new Event('change'));");
      await wait(async()=>{const saved=JSON.parse(await fs.readFile(path.join(qa,'.film-edge-data/preferences.json'),'utf8'));return saved.settings.quality===90&&saved.settings.longEdge===1080;});
      await js("document.getElementById('exportCurrent').click()");
      await wait(()=>js("document.getElementById('toastText').textContent.includes('已保存至「照片导出 B」')"));
      assert.equal((await fs.readdir(folderB)).length,1);
      const saved=JSON.parse(await fs.readFile(path.join(qa,'.film-edge-data/preferences.json'),'utf8'));assert.equal(saved.outputDir,folderB);
      await fs.writeFile(path.join(reportDir,'report.json'),JSON.stringify({workspace:qa,cancelPreservedDirectory:true,chosenDirectory:folderB,batchExportDirectory:folderA,batchOutputs:batch.completed,busyChangeRejected:true,lastExportAndCurrentFolderOpenCorrectly:true,singleExportInChosenDirectory:true,preferenceSavePreservedDirectory:true},null,2));
    }else{
      const boot=await js('window.filmEdge.bootstrap()');assert.equal(boot.outputDir,folderB);assert.equal(await displayed(),folderB);assert.equal(boot.defaults.quality,90);
      await js("(async()=>{await document.fonts.ready;await Promise.all(Array.from(document.querySelectorAll('#preview image'),async image=>{const decoded=new Image();decoded.src=image.getAttribute('href');await decoded.decode();}));await new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve)));return true;})()");
      const screenshot=await window.webContents.capturePage();await fs.writeFile(path.join(reportDir,'preview.png'),screenshot.toPNG());
      const file=path.join(reportDir,'report.json'),report=JSON.parse(await fs.readFile(file,'utf8'));report.restartRestoredDirectory=true;report.screenshot=path.join(reportDir,'preview.png');await fs.writeFile(file,JSON.stringify(report,null,2));console.log(JSON.stringify(report,null,2));
    }
    app.quit();
  }
}
