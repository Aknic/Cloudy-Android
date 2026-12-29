package com.cloudy.player.ui.visual

import com.cloudy.player.ui.visual.BackdropMode.*

// The five landscape scenes share a value-noise field and a cover or scene palette.
// Build only the selected fragment program, keeping the other scenes off the GPU.
internal fun sceneShader(mode: BackdropMode): String = """
uniform float2 iResolution;
uniform float iTime;
uniform float3 iPointer;
uniform float4 uDeep, uC1, uC2, uC3, uC4;

float rand2(float2 p) {
  float3 h = fract(float3(p.xyx) * float3(0.1031,0.1030,0.0973));
  h += dot(h, h.yzx + 33.33);
  return fract((h.x + h.y) * h.z);
}
float field(float2 p) {
  float2 i = floor(p);
  float2 f = fract(p);
  f = f*f*(3.0-2.0*f);
  return mix(mix(rand2(i),rand2(i+float2(1,0)),f.x),
             mix(rand2(i+float2(0,1)),rand2(i+1.0),f.x),f.y);
}
float dust(float2 p, float t) {
  float2 id = floor(p);
  float k = rand2(id);
  float2 q = fract(p) - 0.1 - 0.8*float2(k, rand2(id+2.7));
  return step(0.84,k)*exp(-dot(q,q)*480.0)*(0.65+0.35*sin(t+k*200.0));
}

half4 main(float2 xy) {
  float2 uv = xy / max(iResolution,float2(1.0));
  float2 p = (uv-0.5)*float2(iResolution.x/iResolution.y,1.0);
  float t = iTime;
  float3 c = uDeep.rgb * 0.55;
  ${when (mode) {
    BOKEH -> """
      c += uC2.rgb*(0.8-uv.y*0.65)*(0.3+field(p*3.0+t*0.06));
      for (int i=0; i<3; ++i) {
        float f = float(i);
        float2 g = p*(3.8+f*2.2)+float2(3.7*f+sin(t*0.12+f)*0.3,t*(0.08+f*0.04));
        float k = rand2(floor(g));
        float d = length(fract(g)-0.5);
        float r = 0.08+k*0.27;
        float soft = 0.025+0.046*f;
        c += mix(uC3.rgb,uC4.rgb,k)*step(0.64,k)*(0.15*(1.0-smoothstep(r-soft,r+soft,d))
             +0.14*exp(-abs(d-r)/soft))*(0.65+0.35*sin(t+k*36.0));
      }
    """
    AURORA -> """
      float x = p.x+0.07*sin(t*0.4+p.y*4.0);
      float y = min(uv.y,1.62-uv.y);
      for (int i=0; i<2; ++i) {
        float f=float(i);
        float a=x*4.0+t*0.21+f*3.0;
        float d=0.52+0.13*sin(a)+0.035*sin(a*3.0)-y;
        float beam=field(float2(x*54.0+sin(a)*2.0,t*0.3+f));
        float curtain=exp(-abs(d)*(d>0.0?4.4:26.0))*(0.4+0.65*beam);
        c += mix(uC3.rgb,uC2.rgb,f)*curtain+uC4.rgb*0.16*exp(-abs(d)*65.0);
      }
      c += uC4.rgb*dust(p*50.0,t)*0.35;
      if (uv.y>0.81) c *= 0.18+0.23*field(float2(x*9.0,p.y*280.0+t));
    """
    STARS -> """
      float2 q=p*3.5+float2(t*0.035,t*0.009);
      float m=field(q)+0.55*field(q*2.4+0.3*t)+0.25*field(q*5.6);
      c+=mix(uC1.rgb,uC3.rgb,field(q+3.5))*m*m*0.48;
      c+=uC4.rgb*(dust(p*54.0,t)+0.5*dust(p*103.0,t*1.4));
      float k=fract(t*0.12)*3.2-0.8;
      float2 trail=p-float2(0.48-k,0.42*k-0.38);
      c+=uC4.rgb*exp(-abs(trail.y+0.42*trail.x)*540.0-abs(trail.x)*12.0)*step(0.0,trail.x);
    """
    DEEP -> """
      float a=(p.x-0.1)/(uv.y+0.68);
      float beam=field(float2(a*21.0,t*0.28))+0.45*field(float2(a*56.0,t*0.45));
      c+=mix(uC2.rgb,uC4.rgb,0.35)*beam*beam*exp(-uv.y*3.6);
      c+=uC3.rgb*exp(-uv.y*6.0)*0.6;
      c+=uC4.rgb*(dust(p*37.0+float2(0.0,t*0.35),t)*0.45+dust(p*81.0+t*0.18,t)*0.24);
    """
    MOON -> """
      float2 q=p-float2(0.1*iResolution.x/iResolution.y,-0.285);
      float d=length(q);
      c+=uC3.rgb*(0.8*exp(-d*6.0)+0.95*exp(-d*24.0));
      c+=uC4.rgb*(1.0-smoothstep(0.024,0.028,d)+dust(p*62.0,t)*0.55);
      float hills=0.38+field(float2(p.x*8.0,6.0))*0.043+sin(p.x*9.0)*0.025;
      if(uv.y>hills) c=uDeep.rgb*0.66;
      if(uv.y>0.46) {
        float h=uv.y-0.46;
        float wave=field(float2(q.x*20.0,36.0*log(h+0.04)-t*1.2));
        float glint=exp(-abs(q.x+0.15*(wave-0.5))*(22.0-h*20.0));
        c+=uC2.rgb*wave*0.36+mix(uC3.rgb,uC4.rgb,wave)*glint*wave*wave;
      }
    """
    else -> error("Unsupported scene: $mode")
  }}
  return half4(clamp(c*(1.0-0.26*dot(uv-0.5,uv-0.5)),0.0,1.0),1.0);
}
"""
