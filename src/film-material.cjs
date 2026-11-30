// SpektraLab's developed rebate and edge hues measured from real strips.
// The print response maps additive exposures to linear scan RGB.
const PRINT_POWER=1.45;
const MARK_GAIN=.9;
const toLinear=v=>v<=.04045?v/12.92:((v+.055)/1.055)**2.4;
const toSrgb=v=>v<=.0031308?12.92*v:1.055*v**(1/2.4)-.055;
const cssRgb=linear=>`rgb(${linear.map(v=>Math.round(255*toSrgb(v))).join(' ')})`;
const imprintBlurMM=layout=>layout.fmt.group==='120'?.038:.022;

function filmMaterial(L) {
  const monochrome=L.stock.kind==='b&w negative';
  const mediumFormat=L.fmt.group==='120';
  const cinestill120=mediumFormat&&L.stock.id==='cinestill_800t';
  const rebate=(cinestill120?[4,4,4]:monochrome?[12,12,12]:[14,11,9]).map(v=>toLinear(v/255));
  const ratios=L.stock.look[mediumFormat?'ink120':'ink135'];
  // CineStill 120 uses the pink-white print sampled from the Vision 2383 references.
  const inkRgb=cinestill120?[200,187,201]:L.stock.id==='cinestill_800t'?[200,150,40]:ratios.map(v=>200*v);
  const ink=displayExposure(rebate,inkRgb.map(v=>v/255));
  const fog=cinestill120?[.04,.055,.05]:monochrome?[.58,.58,.58]:[.78,.46,.30];
  const wall=monochrome?[.70,.70,.70]:[1,.42,.12];
  return {rebate,ink,fog,wall};
}

function displayExposure(rebate,srgb) {
  return srgb.map((v,i)=>{
    const light=Math.max(0,(toLinear(v)-rebate[i])/(1-rebate[i]));
    return (-Math.log1p(-light))**(1/PRINT_POWER);
  });
}

function stripeExposure(rebate,hex) {
  const rgb=[1,3,5].map(offset=>parseInt(hex.slice(offset,offset+2),16)/255);
  return displayExposure(rebate,rgb);
}

function develop(rebate,exposure,gain=1) {
  return rebate.map((base,i)=>base+(1-base)*-Math.expm1(-((exposure[i]*gain)**PRINT_POWER)));
}

module.exports={PRINT_POWER,MARK_GAIN,toLinear,cssRgb,filmMaterial,stripeExposure,develop,imprintBlurMM};
