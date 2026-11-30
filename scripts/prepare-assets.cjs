const fs=require('node:fs');
const path=require('node:path');
const sharp=require('sharp');
const {SplitMix64}=require('../src/random.cjs');
const root=path.resolve(__dirname,'..');
(async()=>{
  const dir=path.join(root,'assets/fonts');fs.mkdirSync(dir,{recursive:true});
  for(const w of [400,500,700])fs.copyFileSync(path.join(root,`node_modules/@fontsource/arimo/files/arimo-latin-${w}-normal.woff`),path.join(dir,`arimo-latin-${w}-normal.woff`));
  fs.copyFileSync(path.join(root,'node_modules/@fontsource/arimo/LICENSE'),path.join(dir,'OFL.txt'));
  const rng=new SplitMix64(371),grain=Buffer.alloc(128*128);
  for(let i=0;i<grain.length;i++)grain[i]=Math.round(90+165*rng.uni());
  await sharp(grain,{raw:{width:128,height:128,channels:1}}).png().toFile(path.join(root,'assets/grain.png'));
  const icon=`<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="1024" viewBox="0 0 1024 1024"><defs><linearGradient id="b" x2="0" y2="1"><stop stop-color="#303638"/><stop offset="1" stop-color="#141819"/></linearGradient><linearGradient id="p" x2="1" y2="1"><stop stop-color="#e4be7c"/><stop offset="1" stop-color="#b87e47"/></linearGradient></defs><rect x="24" y="24" width="976" height="976" rx="220" fill="url(#b)"/><rect x="52" y="52" width="920" height="920" rx="192" fill="none" stroke="#fff" stroke-opacity=".09" stroke-width="5"/><g transform="translate(142 198) rotate(-5 370 310)"><rect width="740" height="628" rx="38" fill="#080b0c"/><rect x="45" y="116" width="650" height="396" rx="14" fill="url(#p)"/><path d="M46 432L225 267L377 418L488 319L694 479V510H46Z" fill="#293639"/><circle cx="551" cy="225" r="43" fill="#f5dfad"/><g fill="#eee9df">${[0,1,2,3,4,5,6].map(i=>`<rect x="${49+i*96}" y="32" width="54" height="54" rx="10"/><rect x="${49+i*96}" y="542" width="54" height="54" rx="10"/>`).join('')}</g></g></svg>`;
  fs.writeFileSync(path.join(root,'assets/icon.svg'),icon);
  await sharp(Buffer.from(icon)).resize(512).png().toFile(path.join(root,'assets/icon.png'));
  const png=await sharp(Buffer.from(icon)).resize(256).png().toBuffer();
  const ico=Buffer.alloc(22);ico.writeUInt16LE(1,2);ico.writeUInt16LE(1,4);ico[6]=0;ico[7]=0;ico.writeUInt16LE(1,10);ico.writeUInt16LE(32,12);ico.writeUInt32LE(png.length,14);ico.writeUInt32LE(22,18);
  fs.writeFileSync(path.join(root,'assets/icon.ico'),Buffer.concat([ico,png]));
  if(process.platform==='darwin'){
    const set=path.join(root,'.tmp/FilmEdge.iconset');fs.mkdirSync(set,{recursive:true});
    for(const size of [16,32,128,256,512])for(const scale of [1,2])await sharp(Buffer.from(icon)).resize(size*scale).png().toFile(path.join(set,`icon_${size}x${size}${scale===2?'@2x':''}.png`));
    const chunks=[];
    for(const [type,size] of [['icp4',16],['icp5',32],['icp6',64],['ic07',128],['ic08',256],['ic09',512],['ic10',1024]]) {
      const png=await sharp(Buffer.from(icon)).resize(size).png().toBuffer(),head=Buffer.alloc(8);head.write(type);head.writeUInt32BE(png.length+8,4);chunks.push(head,png);
    }
    const body=Buffer.concat(chunks),head=Buffer.alloc(8);head.write('icns');head.writeUInt32BE(body.length+8,4);fs.writeFileSync(path.join(root,'assets/icon.icns'),Buffer.concat([head,body]));
  }
  console.log('Prepared icons, film grain and bundled OFL font outlines in workspace.');
})().catch(e=>{console.error(e);process.exit(1);});
