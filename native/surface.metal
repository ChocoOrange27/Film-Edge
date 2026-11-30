// Film Edge surface compositor. GPL-3.0-or-later.
// Prepended at runtime: SpektraLab's UNMODIFIED overscan.metal. Its SDF,
// punch tolerances, roughness, penumbra and measured 17um hole edge are used
// directly. The rebate uses a print response fitted to the developed edge hues.

enum : uint { FE_TRANSPARENT, FE_EDGE_GAIN, FE_DATE_GAIN, FE_BASE_R, FE_BASE_G, FE_BASE_B, FE_PRINT_POWER, FE_OPAQUE_PHOTO };

static float3 fe_encode(float3 c) {
    c=max(c,0.0f);
    return select(1.055f*pow(c,float3(1.0f/2.4f))-.055f,12.92f*c,c<=.0031308f);
}
static void fe_hole_shoulder(thread float3& c,thread float3& light,float2 st,device const float* P) {
    if(P[P_PERFORATED]<.5f)return;
    uint hole;const float d=perf_sdf(st,P,hole);const uint seed=uint(P[P_PERF_SEED]);const int h=int(hole&0xffffu);
    const bool white=P[P_HOLES_LIGHT]>.5f;
    if(d>-.03f&&d<.15f){
        const float e=.003f;uint hh;
        const float2 g=float2(perf_sdf(st+float2(e,0),P,hh)-perf_sdf(st-float2(e,0),P,hh),perf_sdf(st+float2(0,e),P,hh)-perf_sdf(st-float2(0,e),P,hh));
        const float2 nrm=g/max(length(g),1e-6f),vdir=float2(P[P_WALL_VS],P[P_WALL_VT]);
        const float per_hole=.4f+.6f*hash_f(h,seed^0xe1u);
        const float patch=smoothstep(.25f,.75f,.5f*(value_noise(st.x/.35f,seed^uint(h))+value_noise(st.y/.35f,seed^uint(h)^0x3cu)));
        const float side=.6f+.8f*max(0.0f,dot(nrm,vdir)),k=per_hole*patch*side;
        const float3 tint=mix(float3(1.0f),float3(P[P_BASE_R],P[P_BASE_G],P[P_BASE_B]),.3f);
        if(d>=0)c+=P[P_WALL_GLOW]*k*exp(-d/P[P_WALL_SCATTER])*tint*(white?light:float3(1.0f));
        else if(white&&hash_f(h,seed^0xe4u)<.5f)light*=1.0f-.12f*k*(1.0f-tint)*exp(d/.012f);
    }
    if(white&&d>=0){const float fl=.012f*hash_f(h,seed^0xc4u)*step(.5f,hash_f(h,seed^0xc5u));c+=fl*exp(-d/.025f)*light;}
}

kernel void fe_surface(device const float* P [[buffer(0)]],
                       device const float* S [[buffer(1)]],
                       texture2d<float,access::read> ink [[texture(0)]],
                       texture2d<float,access::read> date [[texture(1)]],
                       device uchar4* background [[buffer(2)]],
                       device uchar4* foreground [[buffer(3)]],
                       device uchar* picture [[buffer(4)]],
                       device uchar* film [[buffer(5)]],
                       uint2 tid [[thread_position_in_grid]]) {
    const uint w=uint(P[P_CW]),h=uint(P[P_CH]);if(tid.x>=w||tid.y>=h)return;const uint i=tid.y*w+tid.x;
    const float2 st=canvas_to_film(float(tid.x),float(tid.y),P);
    const float body=film_alpha(st,P),d=gate_sdf(st,P);
    const float gate=penumbra(d,P[P_PENUMBRA]);
    const bool transparent=S[FE_TRANSPARENT]>.5f,holes=P[P_PERFORATED]>.5f;
    const bool dateOn=date.get_width()>1||date.get_height()>1;
    const bool holeLight=holes&&!transparent;
    const float3 base=float3(S[FE_BASE_R],S[FE_BASE_G],S[FE_BASE_B]);
    if(transparent&&holes)film[i]=uchar(clamp(body,0.0f,1.0f)*255.0f+.5f);
    picture[i]=uchar(clamp(gate,0.0f,1.0f)*255.0f+.5f);

    // The middle of an opaque photo covers the rebate. Keep that hidden area
    // flat so a high-resolution material file only encodes texture at the edges.
    const float2 inside=min(st-float2(P[P_GS0],P[P_GT0]),float2(P[P_GS0]+P[P_GW],P[P_GT0]+P[P_GH])-st);
    if(S[FE_OPAQUE_PHOTO]>.5f&&gate>=1.0f&&body>=1.0f&&!dateOn&&min(inside.x,inside.y)>max(.25f,2.0f*P[P_PX])){
        background[i]=uchar4(uchar3(fe_encode(base)*255.0f+.5f),255);
        if(holeLight)foreground[i]=uchar4(0);
        return;
    }

    const uint seed=uint(P[P_FOG_SEED]);
    const float grain=(hash_f(int(floor(st.x/.006f))+7919*int(floor(st.y/.006f)),seed)-.5f)*min(1.0f,.024f/P[P_PX]);
    const float mottling=value_noise(st.x/.47f,seed^0x19u)*value_noise(st.y/.39f,seed^0x43u)-.25f;
    const float edge=max(0.0f,min(st.y,P[P_FILM_W]-st.y));
    const float period=max(P[P_FOG_PERIOD],.1f);
    const float fogNoise=.6f*value_noise(st.x/period,seed)+.4f*value_noise(st.x/(.37f*period),seed^0xa5a5a5a5u);
    const float fog=P[P_FOG_AMP]*exp(-edge/max(P[P_FOG_WIDTH],.001f))*(.3f+.7f*fogNoise);
    const float3 fogTint=float3(P[P_FOG_R],P[P_FOG_G],P[P_FOG_B]);
    const float3 rebate=base*(1.0f+grain*.34f+mottling*.10f);
    const float3 mark=(ink.get_width()>1||ink.get_height()>1)?ink.read(tid).rgb:float3(0.0f);
    // The blurred mask carries premultiplied exposure. It develops together with the fog.
    const float3 exposure=(fog*fogTint+mark*S[FE_EDGE_GAIN])*(1.0f+grain*.15f+mottling*.08f);
    float3 c=rebate+(1.0f-rebate)*(1.0f-exp(-pow(exposure,float3(S[FE_PRINT_POWER]))));
    if(d>0.0f&&d<6.0f*P[P_FLARE_WIDTH])
        c+=.003f*P[P_FLARE_AMP]*exp(-d/max(P[P_FLARE_WIDTH],.001f))*mix(float3(1.0f),fogTint,.25f);
    float3 light=float3(P[P_LIGHT_R],P[P_LIGHT_G],P[P_LIGHT_B]);
    fe_hole_shoulder(c,light,st,P);
    background[i]=uchar4(uchar3(clamp(fe_encode(c),0.0f,1.0f)*255.0f+.5f),255);
    if(!dateOn&&!holeLight)return;
    const float dateCoverage=dateOn?date.read(tid).a:0.0f;
    float oa=1.0f-exp(-3.0f*dateCoverage*S[FE_DATE_GAIN]);
    float3 oc=min(float3(1),float3(1.0f,.40f,.13f)*sqrt(max(.05f,S[FE_DATE_GAIN])));
    if(holeLight){
        const float ha=1.0f-body,newAlpha=ha+oa*body;
        oc=newAlpha>1e-6f?(fe_encode(light)*ha+oc*oa*body)/newAlpha:float3(0);oa=newAlpha;
    }
    if(oa<=1e-6f)oc=float3(0);
    foreground[i]=uchar4(uchar3(clamp(oc,0.0f,1.0f)*255.0f+.5f),uchar(clamp(oa,0.0f,1.0f)*255.0f+.5f));
}
