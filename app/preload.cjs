const {contextBridge,ipcRenderer,webUtils}=require('electron');
contextBridge.exposeInMainWorld('filmEdge',{
  bootstrap:()=>ipcRenderer.invoke('bootstrap'),
  importDialog:folder=>ipcRenderer.invoke('import:dialog',!!folder),
  importFiles:files=>ipcRenderer.invoke('import:paths',Array.from(files,file=>webUtils.getPathForFile(file))),
  remove:ids=>ipcRenderer.invoke('images:remove',ids),
  preview:(id,settings,quick)=>ipcRenderer.invoke('preview',id,settings,quick),
  saveState:state=>ipcRenderer.invoke('state:save',state),
  export:jobs=>ipcRenderer.invoke('export:start',jobs),
  cancelExport:()=>ipcRenderer.invoke('export:cancel'),
  chooseOutput:()=>ipcRenderer.invoke('exports:choose'),
  openExports:last=>ipcRenderer.invoke('exports:open',last===true),
  onProgress:callback=>ipcRenderer.on('export:progress',(_event,value)=>callback(value)),
  onMenu:callback=>ipcRenderer.on('menu',(_event,value)=>callback(value)),
});
