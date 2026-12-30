# rig.blend -> pictures for the app. usage: -- scripts work out part [part...]
import sys,os,json; A=sys.argv[sys.argv.index("--")+1:]; sys.path.insert(0,A[0]); raw,out,parts=A[1],A[2],A[3:]
from studio import *
import numpy as np
V=os.environ.get("MODEL"); model(V or "rs25"); studio(); cam=camera(); S.eevee.taa_render_samples=32; vl=bpy.context.view_layer
tmp=f"{raw}/tmp_{os.getpid()}"
AREA=None # only this part of the picture is rendered, to save time
FINE=2 # rendered at twice the size; 1 is enough for what is soft anyway
NEAR={"FR":(20,110,500,600),"RR":(0,110,380,500),"FL":(480,100,840,320),"RL":(380,120,680,300),"TRUNK":(60,0,420,300)}
def render(exr=False):
    n=FINE; S.render.resolution_x,S.render.resolution_y=W*n,H*n
    x0,y0,x1,y1=AREA or (0,0,W,H); S.render.use_border=S.render.use_crop_to_border=AREA is not None
    S.render.border_min_x,S.render.border_max_x,S.render.border_min_y,S.render.border_max_y=[(v+.1)/n for v,n in((x0,W),(x1,W),(H-y1,H),(H-y0,H))] # the .1 keeps the rounding down from losing a pixel
    s=S.render.image_settings; s.file_format="OPEN_EXR" if exr else "PNG"; s.color_mode="RGBA"; s.color_depth="32" if exr else "8"
    f=tmp+(".exr" if exr else ".png"); shot(f); i=D.images.load(f,check_existing=False); i.alpha_mode="PREMUL" if exr else "STRAIGHT"
    a=np.empty((x1-x0)*n*(y1-y0)*n*4,np.float32); assert tuple(i.size)==((x1-x0)*n,(y1-y0)*n),i.size[:]; i.pixels.foreach_get(a); D.images.remove(i); a=a.reshape((y1-y0)*n,(x1-x0)*n,4)[::-1]
    if not exr: a=np.concatenate([a[...,:3]*a[...,3:],a[...,3:]],2)
    full=np.zeros((H,W,4),np.float32); full[y0:y1,x0:x1]=a.reshape(y1-y0,n,x1-x0,n,4).mean((1,3)); return full # premultiplied, screen size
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
info={}; off=0
place=json.load(open(raw+"/info_all.json")) if V else {} # MODEL=rs22: the same pictures of another model, in the places of the first one's
def mine(n): # where a picture of another model is kept
    if V: os.makedirs(f"{out}/{V}",exist_ok=True); return f"{V}/{n}"
    return n
yy,xx=np.mgrid[:H,:W].astype(np.float32)
def rim(n): # nothing may end in a straight line at the edge of the picture
    d=np.minimum.reduce([xx,yy,W-1-xx,H-1-yy])/n; d=np.clip(d,0,1); return (d*d*(3-2*d))[...,None]
def changed(f,b):
    m=(np.abs(f-b).max(2)>.035).astype(np.float32); n=sum(np.roll(np.roll(m,i,0),j,1) for i in(-1,0,1) for j in(-1,0,1)); seed=grow((n>=9)*m,5); m=m*(n>=4)*seed # specks are noise
    return np.clip(blur(grow(m,2),1),0,1)
def swing(name,part,steps=10,**fixed):
    global AREA; AREA=NEAR.get(part)
    if CAR and AREA: a=AREA; AREA=(max(0,a[0]-60),max(0,a[1]-60),min(W,a[2]+60),min(H,a[3]+60))
    op(**fixed); b=render(); fr=[]
    for i in range(1,steps+1):
        op(**fixed,**{part:i/steps}); f=render(); fr.append((f,changed(f,b),black()))
    x0,y0,x1,y1=place.get(name) or crop(np.maximum.reduce([m for _,m,_ in fr])); w=x1-x0; sheet=np.zeros(((y1-y0)*steps,w*2,4),np.float32); dim=np.zeros(((y1-y0)*steps,w,4),np.float32)
    for i,(f,m,k) in enumerate(fr):
        m=m[y0:y1,x0:x1,None]; s=slice(i*(y1-y0),(i+1)*(y1-y0)); sheet[s,:w]=straight(f[y0:y1,x0:x1]*m); sheet[s,w:,3:]=m; dim[s]=opaque(k[y0:y1,x0:x1]*(m>0))
    name=mine(name)
    save(name,sheet,88); save(name+"_k",dim,84); info[name]=[int(v) for v in (x0,y0,x1,y1)]; AREA=None; op()
def together(*keys): # all lamps of a car of its own that are listed under these names
    u=[emit([n],c,p) for k in keys for n,c,p in CAR[k]]; a=render(True)[...,:3]; [f() for f in u]; return np.maximum(0,a-.002)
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
    if not V: b=render(); save("car_body",straight(b),94); save("car_body_k",opaque(black()),92)
    P=[(0,0),(3,0),(0,1.52),(3,1.52),(1.5,.7)]; q=[px((-.76+l,-1.2836+k,-.275)) for k,l in P]; info["ground"]=[(k,l,x,y) for (k,l),(x,y) in zip(P,q)]
    e=D.objects
    fr=[]; ks=[]
    for i in range(12):
        for w,s in (("WFR",1),("WRR",1),("WFL",1),("WRL",1)): e["H_"+w].rotation_euler=(math.radians(6*i),0,0) # forwards is towards -y
        fr.append(render()); ks.append(black())
    for w in ("WRR",):
        cx,cy=px(e["H_"+w].location); yy,xx=np.mgrid[:H,:W]; near=(np.hypot(xx-cx,yy-cy)<125).astype(np.float32)
        m=np.maximum.reduce([np.abs(f-fr[0]).max(2) for f in fr])*near; m=(m>.03).astype(np.float32); n=sum(np.roll(np.roll(m,i,0),j,1) for i in(-1,0,1) for j in(-1,0,1)); m=np.clip(blur(grow(m*(n>=4),3)[...],1),0,1)
        x0,y0,x1,y1=place.get("wheel_rear") or crop(m); all_=fr+[np.mean(fr,0)]; h=y1-y0; sheet=np.zeros((h*13,x1-x0,4),np.float32)
        for i,f in enumerate(all_): sheet[i*h:(i+1)*h]=straight(f[y0:y1,x0:x1]*m[y0:y1,x0:x1,None])
        dim=np.concatenate([opaque(f[y0:y1,x0:x1]*(m[y0:y1,x0:x1,None]>0)) for f in ks+[np.mean(ks,0)]],0)
        n=mine("wheel_rear"); save(n,sheet,90); save(n+"_k",dim,86); info[n]=[int(v) for v in (x0,y0,x1,y1)]
amber,cool=(1,.30,.01),(.86,.93,1); strip={"r":["polySurface100"],"l":["Object079"]}; mirror={"r":["Object049"],"l":["GN_PARTS_v02_VEZEL_RS_Parts_shell_101.001"]}
low=["Plane001","shell_0_17","shell_0_023"]; chrome=["shell_111_chrome","shell_118_chrome","shell_113_chrome","shell_120_chrome"]
def glow(a,k=.9): return rim(28)*tone(a+blur(a,3)*k*.35+blur(a,14)*k*.35)
if "light" in parts and CAR: # its turn signals are single lamps: they blink, and do not run
    dark(); additive("lamp_low",glow(together("low"),.4))
    for s in "rl": additive("lamp_turn_"+s,glow(together(s),1.2)); additive("lamp_mirror_"+s,glow(together("mirror_"+s),1.2))
elif "light" in parts:
    dark(); night=render(True)[...,:3]; print("NIGHT",night.max())
    for s in "rl":
        additive("lamp_strip_"+s,glow(lit(strip[s],cool,2.2))); running("lamp_turn_"+s,lit(strip[s],amber,2.6),-1 if s=="r" else 1,1.2)
        additive("lamp_mirror_"+s,glow(lit(mirror[s],amber,4),1.2))
    additive("lamp_low",glow(lit(low,cool,2)+lit(chrome,cool,.5),.4))
def edges(): # only reflections, so the paint keeps its colour and just the edges take the accent
    if CAR: p=D.materials["pearl"].node_tree.nodes["Principled BSDF"].inputs; p["Coat Roughness"].default_value=.22; p["Roughness"].default_value=.42 # a coarse mesh shows crooked lines otherwise
    dark(True)
    for a in (((-3.5,7,3.0),(0,1,.8),(5,.8),300),((6.5,2.5,2.2),(0,0,.8),(5,.6),320),((0,2.5,4.5),(0,.5,1),(1.2,4),60),((-6,-2.5,-.2),(0,-.3,.1),(6,.2),70)): light(*a,rim=True).data.diffuse_factor=0
    for m in D.materials:
        if m.name in("windows_glass","widowsglass_int"): m.node_tree.nodes["Principled BSDF"].inputs["Specular IOR Level"].default_value=0
if "accent" in parts:
    edges(); a=render(True); g=a[...,:3].mean(2,keepdims=True)
    if not CAR: g=g*np.clip(np.hypot((xx-525)/75,(yy-445)/62)*1.6-.9,0,1)[...,None]; # a crooked reflection on the bumper
    additive("car_accent",np.repeat(np.clip(g,0,1)**.9*.85,3,2)) # not brightened, so the paint stays white
def shade():
    S.render.engine="CYCLES"; S.cycles.samples=96; S.cycles.use_denoising=True; S.cycles.max_bounces=2; S.render.resolution_percentage=100
    for o in list(D.objects):
        if o.type=="LIGHT": D.objects.remove(o)
        elif o.type=="MESH": o.is_holdout=False
    S.world.node_tree.nodes["Background"].inputs[0].default_value=(1,1,1,1); S.world.node_tree.nodes["Background"].inputs[1].default_value=1
    bpy.ops.mesh.primitive_plane_add(size=40,location=(0,0,-.278)); p=bpy.context.object; p.is_shadow_catcher=True
    for o in D.objects:
        if o.type=="MESH" and o is not p: o.visible_camera=False
if "shadow" in parts:
    shade(); a=render(); al=blur(a[...,3],2); print("SHADOW max",al.max()); al=np.clip((al-.06)*1.35,0,.95)*rim(70)[...,0]**.5; s=np.zeros((H,W,4),np.float32); s[...,3]=al; save("car_shadow",s,80)
def steer(rows,left=False):
    """the front wheels at every steering angle: for the right one every picture of a turn, the blur and the cut-out"""
    global AREA; H_=D.objects; arm={}
    for side,x in (("R",-.76),("L",.76)):
        e=D.objects.new("H_S"+side,None); S.collection.objects.link(e); e.location=H_["H_WF"+side].location if CAR else (x,-1.2836,.0732); arm[side]=e
    vl.update()
    for o in list(D.objects): # brake disc and caliper turn along, but do not spin
        if o.type!="MESH" or o.parent: continue
        if o.get("arm"): e=arm[o["arm"]]; o.parent=e; o.matrix_parent_inverse=e.matrix_world.inverted(); continue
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
    np.savez(f"{raw}/{V or ''}{'left' if left else 'steer_'+str(rows[0])}.npz",**{f"f{k}":v[0].astype(np.float16) for k,v in got.items()},**{f"m{k}":v[1] for k,v in got.items()},**{f"k{k}":v[2].astype(np.float16) for k,v in got.items()})
if "left" in parts: steer(list(range(17)),True)
for p in parts:
    if p.startswith("steer"): steer(list(range(*map(int,p[5:].split("-")))))
if "wheels" in parts:
    right={}
    for f in __import__("glob").glob(f"{raw}/{V or ''}steer_*.npz"): right.update(np.load(f))
    for n,got,(ax,ay,bx,by),(fx,tx),cols in (("wheel_front",right,(330,370,800,600),(330,600),9),("wheel_left",dict(np.load(f"{raw}/{V or ''}left.npz")),(620,440,890,600),(620,890),1)):
        def full(a): o=np.zeros((H,W)+a.shape[2:],np.float32); o[ay:by,ax:bx]=a; o[:,:fx]=0; o[:,tx:]=0; return o
        ms=[full(got[f"m{k}"]) for k in range(17)]
        if np.max(ms)<.01: print("UNSEEN",n); continue # a low car hides its other front wheel
        x0,y0,x1,y1=place.get(n) or crop(np.maximum.reduce(ms),1); w,h=x1-x0,y1-y0; sheet=np.zeros((h*17,w*(cols+1),4),np.float32); dim=np.zeros((h*17,w*cols,4),np.float32)
        for k in range(17):
            mk=ms[k][y0:y1,x0:x1,None]
            for c in range(cols): sheet[k*h:(k+1)*h,c*w:(c+1)*w]=straight(full(got[f"f{k}"][c].astype(np.float32))[y0:y1,x0:x1]*mk); dim[k*h:(k+1)*h,c*w:(c+1)*w]=opaque(full(got[f"k{k}"][c].astype(np.float32))[y0:y1,x0:x1]*(mk>0))
            sheet[k*h:(k+1)*h,cols*w:,3:]=mk
        n=mine(n); save(n,sheet,86); save(n+"_k",dim,82); info[n]=[int(v) for v in (x0,y0,x1,y1)]
for p in parts:
    if p in("FR","FL","RR","RL","HOOD","TRUNK"): swing("door_"+p.lower(),p,36 if p=="TRUNK" and not CAR else 10)
if "RR2" in parts: swing("door_rr2","RR",FR=1)
def turntable(): # a wider picture, as from the side the car is longer. Gives what turns the car to one of the 72 sides
    global W,off,yy,xx; wide=1120; k=W/wide; cam.data.lens*=k; cam.data.shift_x*=k; cam.data.shift_y*=k; off=(wide-W)//2; W=wide; S.render.resolution_x=W*2; yy,xx=np.mgrid[:H,:W].astype(np.float32)
    root=D.objects.new("ROOT",None); S.collection.objects.link(root); root.location=(0,.022,0); vl.update()
    for o in list(D.objects):
        if o is not root and o.type not in("LIGHT","CAMERA") and not o.parent: o.parent=root; o.matrix_parent_inverse=root.matrix_world.inverted()
    def turn(i): root.rotation_euler=(0,0,math.radians(5*i))
    return turn
def cut(n,a,q,box,half=False): # writes this part of a picture; half: soft things, at half the size
    x0,y0,x1,y1=box
    if half: x0,y0=x0//2*2,y0//2*2; x1,y1=x0+(x1-x0+1)//2*2,y0+(y1-y0+1)//2*2; a=np.pad(a,((0,2),(0,2),(0,0))); a=a[y0:y1,x0:x1].reshape((y1-y0)//2,2,(x1-x0)//2,2,a.shape[2]).mean((1,3))
    else: a=a[y0:y1,x0:x1]
    os.makedirs(os.path.dirname(f"{out}/{n}"),exist_ok=True); save(n,a if a.shape[2]==4 else see(a),q); info[n]=[int(x0-off),int(y0),int(x1-off),int(y1)]
def spin(name,i,a,q,m=None,half=False,of="spin"): # cut to what is there
    m=a.max(2) if m is None else m
    if m.max()>=.03: cut(f"{of}/{i:02d}_{name}",a,q,crop(m*(m>.02)),half)
def lamps(i,of,red,back): # head and tail lamps, then the turn signals of each side. The names and strengths at the back depend on the model
    if CAR:
        spin("lamps",i,glow(together("low","tail"),.7),84,of=of)
        for s in "rl": spin("turn_"+s,i,glow(together(s,"mirror_"+s,"back_"+s),1.2),84,of=of)
        return
    lit=lambda *u: (np.maximum(0,render(True)[...,:3]-.002),[f() for f in u])[0]
    spin("lamps",i,glow(lit(emit(strip["r"]+strip["l"],cool,2.2),emit(low,cool,2),emit(chrome,cool,.5),emit(red[0],(1,.012,.008),red[1])),.7),84,of=of)
    for s,x in (("r",-1),("l",1)):
        side=[o.name for o in D.objects if o.name.startswith(back[0]) and sum(v[0] for v in o.bound_box)*x>0]
        spin("turn_"+s,i,glow(lit(emit(strip[s],amber,2.6),emit(mirror[s],amber,4),emit(side,amber,back[1])),1.2),84,of=of)
def glance(): return np.repeat(np.clip(render(True)[...,:3].mean(2,keepdims=True),0,1)**.9*.85,3,2)
def rolling(i,of="spin"): # the blur of turning wheels
    global FINE; FINE=1; fr=[render()]
    for j in range(1,5):
        for w in ("WFR","WRR","WFL","WRL"): D.objects["H_"+w].rotation_euler=(math.radians(14.4*j),0,0)
        fr.append(render())
    for w in ("WFR","WRR","WFL","WRL"): D.objects["H_"+w].rotation_euler=(0,0,0)
    FINE=2; m=np.maximum.reduce([changed(f,fr[0]) for f in fr[1:]]); spin("wheels",i,straight(np.mean(fr,0)*m[...,None]),80,m,of=of)
def islands(m,near=24): # boxes around what is marked, things close together in one
    B=[]
    g=m[:H//8*8,:W//8*8].reshape(H//8,8,W//8,8).max((1,3))>.01
    for y,x in zip(*np.where(g)): B.append([x*8,y*8,x*8+8,y*8+8])
    i=0
    while i<len(B):
        a=B[i]; hit=[j for j in range(len(B)) if j!=i and B[j][0]<=a[2]+near and B[j][2]>=a[0]-near and B[j][1]<=a[3]+near and B[j][3]>=a[1]-near]
        if hit: B=[b for j,b in enumerate(B) if j not in hit and j!=i]+[[*(min(q) for q in list(zip(*([a]+[B[j] for j in hit])))[:2]),*(max(q) for q in list(zip(*([a]+[B[j] for j in hit])))[2:])]]; i=0
        else: i+=1
    return [(int(max(0,a-2)),int(max(0,b-2)),int(min(W,c+2)),int(min(H,d+2))) for a,b,c,d in sorted(B) if (m[b:d,a:c]>.01).sum()>12]
for p in parts: # spin0-72: the whole car, every 5 degrees
    if not p.startswith("spin"): continue
    steps=range(*map(int,p[4:].split("-"))); turn=turntable()
    for i in steps:
        turn(i); fr=[render()]; kk=opaque(black()); a=straight(fr[0]); m=fr[0][...,3]
        spin("body",i,a,88); kk[...,3]=1; spin("body_k",i,kk,80,m)
        rolling(i)
    dark()
    for i in steps: turn(i); lamps(i,"spin",(["polySurface122_redglass"],3),(("polySurface193_Material #45","Object003_Material","Object004_Material"),5))
    edges()
    for i in steps: turn(i); spin("edges",i,glance(),84,half=True)
    shade(); S.cycles.samples=48
    for i in steps:
        turn(i); a=render(); al=blur(a[...,3],2); al=np.clip((al-.06)*1.35,0,.95)*rim(70)[...,0]**.5; s=np.zeros((H,W,4),np.float32); s[...,3]=al; spin("shadow",i,s,76,al,half=True)
# models0-72: what the other models show instead, as patches for the pictures of the first one, whose places are in info_all.json. "-1" and "-2" are put into the
# picture of the same name; without a number it takes the place of the whole picture
TAIL={"el22":((["EL_RedMain"],4.5),("EL_DRLs",8)),"rs22":((["RS_RedMain"],10),("RS_DRLs",18))}
for p in parts:
    if not p.startswith("models"): continue
    steps=range(*map(int,p[6:].split("-"))); base=json.load(open(raw+"/info_all.json")); turn=turntable(); where={}
    def patch(v,name,i,a,q,boxes,half=False):
        b=info.get(f"spin/{i:02d}_{name}") or base[f"spin/{i:02d}_{name}"]; b=(b[0]+off,b[1],b[2]+off,b[3])
        for k,(x0,y0,x1,y1) in enumerate(boxes):
            x0,y0,x1,y1=max(x0,b[0]),max(y0,b[1]),min(x1,b[2]),min(y1,b[3])
            if half: x0,y0,x1,y1=(x0+1)//2*2,(y0+1)//2*2,x1//2*2,y1//2*2
            if x1-x0>3 and y1-y0>3: cut(f"{v}/{i:02d}_{name}-{k+1}",a,q,(x0,y0,x1,y1),half)
    def first(v,name,a,q,boxes): # the usual view has pictures of its own
        b=base.get(name,(0,0,900,600)); b=(b[0]+off,b[1],b[2]+off,b[3])
        for k,(x0,y0,x1,y1) in enumerate(boxes): cut(f"{v}/{name}-{k+1}",a,q,(max(x0,b[0]),max(y0,b[1]),min(x1,b[2]),min(y1,b[3])))
    for i in steps:
        turn(i); model("rs25"); vl.update(); b=render()
        if 12<=i<=48: spin("body",i,straight(b),88); spin("body_k",i,opaque(black()),80,b[...,3]) # the name at the back
        for v in TAIL:
            model(v); f=render(); m=changed(f,b); m=np.maximum(m,(f[...,3]<b[...,3]-.03)*1.0); boxes=where[v,i]=islands(m)
            if v=="rs22" and f"spin/{i:02d}_wheels" in base: rolling(i,v)
            if not boxes: continue
            AREA=tuple(q(e) for q,e in zip((min,min,max,max),zip(*boxes))); k=opaque(black()); AREA=None; a=straight(f); patch(v,"body",i,a,88,boxes); patch(v,"body_k",i,k,80,boxes); print("BOX",v,i,boxes)
            if i==0: first(v,"car_body",a,94,boxes); first(v,"car_body_k",k,92,boxes)
    dark(); FINE=1
    for i in steps:
        if 3<i<62:
            turn(i)
            for v,(red,back) in TAIL.items(): model(v); lamps(i,v,red,back)
    edges()
    for i in steps:
        turn(i)
        for v in TAIL:
            if not where[v,i]: continue
            model(v); FINE=2 if i==0 else 1; a=glance(); patch(v,"edges",i,a,84,where[v,i],True)
            if i==0: a=a*np.clip(np.hypot((xx-off-525)/75,(yy-445)/62)*1.6-.9,0,1)[...,None]; first(v,"car_accent",a,88,where[v,i])
json.dump(info,open(f"{raw}/info_{V or ''}{parts[0]}.json","w")); print("INFO",info)
