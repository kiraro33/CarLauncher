# rig.blend -> pictures for the app. usage: -- scripts work out part [part...]
import sys,os,json; A=sys.argv[sys.argv.index("--")+1:]; sys.path.insert(0,A[0]); raw,out,parts=A[1],A[2],A[3:]
from studio import *
import numpy as np
studio(); cam=camera(); S.eevee.taa_render_samples=32; vl=bpy.context.view_layer
tmp=f"{raw}/tmp_{os.getpid()}"
AREA=None # only this part of the picture is rendered, to save time
NEAR={"FR":(20,110,500,600),"RR":(0,110,380,500),"FL":(480,100,840,320),"RL":(380,120,680,300),"TRUNK":(60,0,420,300)}
def render(exr=False):
    x0,y0,x1,y1=AREA or (0,0,W,H); S.render.use_border=S.render.use_crop_to_border=AREA is not None
    S.render.border_min_x,S.render.border_max_x,S.render.border_min_y,S.render.border_max_y=x0/W,x1/W,1-y1/H,1-y0/H
    s=S.render.image_settings; s.file_format="OPEN_EXR" if exr else "PNG"; s.color_mode="RGBA"; s.color_depth="32" if exr else "8"
    f=tmp+(".exr" if exr else ".png"); shot(f); i=D.images.load(f,check_existing=False); i.alpha_mode="PREMUL" if exr else "STRAIGHT"
    a=np.empty((x1-x0)*2*(y1-y0)*2*4,np.float32); assert tuple(i.size)==((x1-x0)*2,(y1-y0)*2),i.size[:]; i.pixels.foreach_get(a); D.images.remove(i); a=a.reshape((y1-y0)*2,(x1-x0)*2,4)[::-1]
    if not exr: a=np.concatenate([a[...,:3]*a[...,3:],a[...,3:]],2)
    full=np.zeros((H,W,4),np.float32); full[y0:y1,x0:x1]=a.reshape(y1-y0,2,x1-x0,2,4).mean((1,3)); return full # premultiplied, screen size
def save(name,a,q=92): # a straight RGBA, top row first
    h,w=a.shape[:2]; i=D.images.new(name,w,h,alpha=True); i.alpha_mode="STRAIGHT"; i.pixels.foreach_set(np.clip(a[::-1],0,1).astype(np.float32).ravel()); i.file_format="WEBP"; i.filepath_raw=f"{out}/{name}.webp"; i.save(quality=q); D.images.remove(i)
def straight(p): return np.concatenate([p[...,:3]/np.maximum(p[...,3:],1e-4),p[...,3:]],2)
def blur(a,r):
    x=np.arange(-3*r,3*r+1); k=np.exp(-x*x/(2*r*r)); k/=k.sum(); 
    for ax in (0,1): a=np.apply_along_axis(lambda v:np.convolve(v,k,"same"),ax,a)
    return a
def grow(m,n):
    for _ in range(n): m=np.maximum.reduce([m,np.roll(m,1,0),np.roll(m,-1,0),np.roll(m,1,1),np.roll(m,-1,1)])
    return m
def crop(m,pad=2):
    y,x=np.where(m>.01); return max(0,x.min()-pad),max(0,y.min()-pad),min(W,x.max()+pad+1),min(H,y.max()+pad+1)
coat=D.materials["pearl"].node_tree.nodes["Principled BSDF"].inputs["Base Color"]; white=tuple(coat.default_value)
def black(): # the same picture with black paint: what the paint reflects. The app mixes the two into any colour
    coat.default_value=(0,0,0,1); f=render(); coat.default_value=white; return f
def opaque(p): k=straight(p); k[...,3]=1; return k
info={}
yy,xx=np.mgrid[:H,:W].astype(np.float32)
def rim(n): # nothing may end in a straight line at the edge of the picture
    d=np.minimum.reduce([xx,yy,W-1-xx,H-1-yy])/n; d=np.clip(d,0,1); return (d*d*(3-2*d))[...,None]
def changed(f,b):
    m=(np.abs(f-b).max(2)>.035).astype(np.float32); n=sum(np.roll(np.roll(m,i,0),j,1) for i in(-1,0,1) for j in(-1,0,1)); seed=grow((n>=9)*m,5); m=m*(n>=4)*seed # specks are noise
    return np.clip(blur(grow(m,2),1),0,1)
def swing(name,part,steps=10,**fixed):
    global AREA; AREA=NEAR.get(part)
    op(**fixed); b=render(); fr=[]
    for i in range(1,steps+1):
        op(**fixed,**{part:i/steps}); f=render(); fr.append((f,changed(f,b),black()))
    x0,y0,x1,y1=crop(np.maximum.reduce([m for _,m,_ in fr])); w=x1-x0; sheet=np.zeros(((y1-y0)*steps,w*2,4),np.float32); dim=np.zeros(((y1-y0)*steps,w,4),np.float32)
    for i,(f,m,k) in enumerate(fr):
        m=m[y0:y1,x0:x1,None]; s=slice(i*(y1-y0),(i+1)*(y1-y0)); sheet[s,:w]=straight(f[y0:y1,x0:x1]*m); sheet[s,w:,3:]=m; dim[s]=opaque(k[y0:y1,x0:x1]*(m>0))
    save(name,sheet,88); save(name+"_k",dim,84); info[name]=[int(v) for v in (x0,y0,x1,y1)]; AREA=None; op()
def lit(names,col,power,cx=None,mirror=False):
    u=emit(names,col,power); a=render(True)[...,:3]; u(); return np.maximum(0,a-night-.002)
def tone(a): return np.clip(a/np.maximum(1,a.max(2,keepdims=True)),0,1)**(1/2.2)
def additive(name,a,q=88):
    m=a.max(2); print("LAMP",name,round(float(m.max()),3))
    if m.max()<.05: return
    x0,y0,x1,y1=crop(m*(m>.02)); c=a[y0:y1,x0:x1]; save(name,see(c),q); info[name]=[int(v) for v in (x0,y0,x1,y1)]
def see(c): k=c.max(2,keepdims=True); return np.concatenate([c/np.maximum(k,1e-3),k],2) # alpha = brightness, so adding it never darkens
def running(name,a,outwards,k):
    """the turn signal in eight steps, each LED after the one before"""
    m=a.max(2)>.5; x=np.where(m)[1]; lo,hi=np.percentile(x,.5),np.percentile(x,99.5); fr=[]
    for i in range(1,9):
        c=a.copy(); w=(hi-lo)*i/8
        if outwards<0: c[:,:int(hi-w)]=0
        else: c[:,int(lo+w)+1:]=0
        if i==8: c=a
        fr.append(glow(c,k))
    m=fr[-1].max(2); x0,y0,x1,y1=crop(m*(m>.02)); save(name,np.concatenate([see(f[y0:y1,x0:x1]) for f in fr],0),88); info[name]=[int(v) for v in (x0,y0,x1,y1)]
def dark(rims=False):
    for o in D.objects:
        if o.type=="LIGHT": o.hide_render=True
    S.world.node_tree.nodes["Background"].inputs[1].default_value=0
if "body" in parts:
    b=render(); save("car_body",straight(b),94); save("car_body_k",opaque(black()),92)
    P=[(0,0),(3,0),(0,1.52),(3,1.52),(1.5,.7)]; q=[px((-.76+l,-1.2836+k,-.275)) for k,l in P]; info["ground"]=[(k,l,x,y) for (k,l),(x,y) in zip(P,q)]
    e=D.objects
    fr=[]; ks=[]
    for i in range(12):
        for w,s in (("WFR",1),("WRR",1),("WFL",1),("WRL",1)): e["H_"+w].rotation_euler=(math.radians(6*i),0,0) # forwards is towards -y
        fr.append(render()); ks.append(black())
    for w in ("WRR",):
        cx,cy=px(e["H_"+w].location); yy,xx=np.mgrid[:H,:W]; near=(np.hypot(xx-cx,yy-cy)<125).astype(np.float32)
        m=np.maximum.reduce([np.abs(f-fr[0]).max(2) for f in fr])*near; m=(m>.03).astype(np.float32); n=sum(np.roll(np.roll(m,i,0),j,1) for i in(-1,0,1) for j in(-1,0,1)); m=np.clip(blur(grow(m*(n>=4),3)[...],1),0,1)
        x0,y0,x1,y1=crop(m); all_=fr+[np.mean(fr,0)]; h=y1-y0; sheet=np.zeros((h*13,x1-x0,4),np.float32)
        for i,f in enumerate(all_): sheet[i*h:(i+1)*h]=straight(f[y0:y1,x0:x1]*m[y0:y1,x0:x1,None])
        dim=np.concatenate([opaque(f[y0:y1,x0:x1]*(m[y0:y1,x0:x1,None]>0)) for f in ks+[np.mean(ks,0)]],0)
        n="wheel_rear"; save(n,sheet,90); save(n+"_k",dim,86); info[n]=[int(v) for v in (x0,y0,x1,y1)]
if "light" in parts:
    dark(); night=render(True)[...,:3]; print("NIGHT",night.max()); amber,cool=(1,.30,.01),(.86,.93,1)
    def glow(a,k=.9): return rim(28)*tone(a+blur(a,3)*k*.35+blur(a,14)*k*.35)
    strip={"r":["polySurface100"],"l":["Object079"]}
    for s in "rl":
        additive("lamp_strip_"+s,glow(lit(strip[s],cool,2.2))); running("lamp_turn_"+s,lit(strip[s],amber,2.6),-1 if s=="r" else 1,1.2)
        additive("lamp_mirror_"+s,glow(lit([{"r":"Object049","l":"GN_PARTS_v02_VEZEL_RS_Parts_shell_101.001"}[s]],amber,4),1.2))
    additive("lamp_low",glow(lit(["Plane001","shell_0_17","shell_0_023"],cool,2)+lit(["shell_111_chrome","shell_118_chrome","shell_113_chrome","shell_120_chrome"],cool,.5),.4))
if "accent" in parts:
    dark(True)
    # only reflections, so the paint keeps its colour and just the edges take the accent
    for a in (((-3.5,7,3.0),(0,1,.8),(5,.8),300),((6.5,2.5,2.2),(0,0,.8),(5,.6),320),((0,2.5,4.5),(0,.5,1),(1.2,4),60),((-6,-2.5,-.2),(0,-.3,.1),(6,.2),70)): light(*a,rim=True).data.diffuse_factor=0
    for m in D.materials:
        if m.name in("windows_glass","widowsglass_int"): m.node_tree.nodes["Principled BSDF"].inputs["Specular IOR Level"].default_value=0
    a=render(True); g=a[...,:3].mean(2,keepdims=True); g=g*np.clip(np.hypot((xx-525)/75,(yy-445)/62)*1.6-.9,0,1)[...,None]; # a crooked reflection on the bumper
    additive("car_accent",np.repeat(np.clip(g,0,1)**.9*.85,3,2)) # not brightened, so the paint stays white
if "shadow" in parts:
    S.render.engine="CYCLES"; S.cycles.samples=96; S.cycles.use_denoising=True; S.cycles.max_bounces=2; S.render.resolution_percentage=100
    for o in list(D.objects):
        if o.type=="LIGHT": D.objects.remove(o)
        elif o.type=="MESH": o.is_holdout=False
    S.world.node_tree.nodes["Background"].inputs[0].default_value=(1,1,1,1); S.world.node_tree.nodes["Background"].inputs[1].default_value=1
    bpy.ops.mesh.primitive_plane_add(size=40,location=(0,0,-.278)); p=bpy.context.object; p.is_shadow_catcher=True
    for o in D.objects:
        if o.type=="MESH" and o is not p: o.visible_camera=False
    a=render(); al=blur(a[...,3],2); print("SHADOW max",al.max()); al=np.clip((al-.06)*1.35,0,.95)*rim(70)[...,0]**.5; s=np.zeros((H,W,4),np.float32); s[...,3]=al; save("car_shadow",s,80)
def steer(rows,left=False):
    """the front wheels at every steering angle: for the right one every picture of a turn, the blur and the cut-out"""
    global AREA; H_=D.objects; arm={}
    for side,x in (("R",-.76),("L",.76)):
        e=D.objects.new("H_S"+side,None); S.collection.objects.link(e); e.location=(x,-1.2836,.0732); arm[side]=e
    vl.update()
    for o in list(D.objects): # brake disc and caliper turn along, but do not spin
        if o.type!="MESH" or o.parent: continue
        c=[Vector(v) for v in o.bound_box]; lo=[min(v[i] for v in c) for i in range(3)]; hi=[max(v[i] for v in c) for i in range(3)]
        if lo[1]>-1.55 and hi[1]<-1.05 and hi[2]<.3 and lo[2]>-.12 and (lo[0]>.7 or hi[0]<-.7):
            e=arm["L" if lo[0]>0 else "R"]; o.parent=e; o.matrix_parent_inverse=e.matrix_world.inverted(); print("ARM",o.name)
    for side in "RL":
        w=H_["H_WF"+side]; p=arm[side]; m=w.matrix_world.copy(); w.parent=p; w.matrix_parent_inverse=p.matrix_world.inverted()
    AREA=(620,440,890,600) if left else (330,370,800,600); b=render(); got={}; ax,ay,bx,by=AREA
    for row in rows:
        for p in arm.values(): p.rotation_euler=(0,0,math.radians(4*(row-8))) # to the car's left is plus
        fr=[]; ks=[]
        for i in range(1 if left else 8):
            for side in "RL": H_["H_WF"+side].rotation_euler=(math.radians(9*i),0,0)
            fr.append(render()); ks.append(black())
        m=np.maximum.reduce([changed(f,b) for f in fr]); got[row]=(np.stack(fr+[np.mean(fr,0)])[:,ay:by,ax:bx],m[ay:by,ax:bx],np.stack(ks+[np.mean(ks,0)])[:,ay:by,ax:bx])
    np.savez(f"{raw}/{'left' if left else 'steer_'+str(rows[0])}.npz",**{f"f{k}":v[0].astype(np.float16) for k,v in got.items()},**{f"m{k}":v[1] for k,v in got.items()},**{f"k{k}":v[2].astype(np.float16) for k,v in got.items()})
if "left" in parts: steer(list(range(17)),True)
for p in parts:
    if p.startswith("steer"): steer(list(range(*map(int,p[5:].split("-")))))
if "wheels" in parts:
    right={}
    for f in __import__("glob").glob(raw+"/steer_*.npz"): right.update(np.load(f))
    for n,got,(ax,ay,bx,by),(fx,tx),cols in (("wheel_front",right,(330,370,800,600),(330,600),9),("wheel_left",dict(np.load(raw+"/left.npz")),(620,440,890,600),(620,890),1)):
        def full(a): o=np.zeros((H,W)+a.shape[2:],np.float32); o[ay:by,ax:bx]=a; o[:,:fx]=0; o[:,tx:]=0; return o
        ms=[full(got[f"m{k}"]) for k in range(17)]; x0,y0,x1,y1=crop(np.maximum.reduce(ms),1); w,h=x1-x0,y1-y0; sheet=np.zeros((h*17,w*(cols+1),4),np.float32); dim=np.zeros((h*17,w*cols,4),np.float32)
        for k in range(17):
            mk=ms[k][y0:y1,x0:x1,None]
            for c in range(cols): sheet[k*h:(k+1)*h,c*w:(c+1)*w]=straight(full(got[f"f{k}"][c].astype(np.float32))[y0:y1,x0:x1]*mk); dim[k*h:(k+1)*h,c*w:(c+1)*w]=opaque(full(got[f"k{k}"][c].astype(np.float32))[y0:y1,x0:x1]*(mk>0))
            sheet[k*h:(k+1)*h,cols*w:,3:]=mk
        save(n,sheet,86); save(n+"_k",dim,82); info[n]=[int(v) for v in (x0,y0,x1,y1)]
for p in parts:
    if p in("FR","FL","RR","RL","HOOD","TRUNK"): swing("door_"+p.lower(),p,36 if p=="TRUNK" else 10)
if "RR2" in parts: swing("door_rr2","RR",FR=1)
json.dump(info,open(f"{raw}/info_{parts[0]}.json","w")); print("INFO",info)
