# rig.blend (RS 2025) + el.blend (EL 2022, from place22.py) -> all.blend: one car, and for each model the grille and tail lamps that only it has.
# A part that not every model has carries the property "only": the models that show it. usage: rig.blend -- el.blend all.blend
import bpy,bmesh,sys
import numpy as np
from mathutils import Vector
from mathutils.geometry import convex_hull_2d
src,out=sys.argv[-2:]; S=bpy.context.scene; D=bpy.data
rig=[o for o in D.objects if o.type=="MESH" and o.data.vertices]
with D.libraries.load(src) as (a,b): b.objects=[n for n in a.objects if n.startswith("EL_")]
E={o.name:o for o in b.objects}
def box(o): v=np.array([(o.matrix_world@v.co)[:] for v in o.data.vertices]); return v.min(0),v.max(0)
B={n:box(o) for n,o in E.items()}
def only(o,*m): o["only"]=" ".join(m); return o
trunk=D.objects["H_TRUNK"]
def add(n,*m): # a part of the EL; what sits on the tailgate moves with it
    o=E[n]; S.collection.objects.link(o)
    if B[n][0][1]>1.6 and abs(B[n][0][0])<.62 and abs(B[n][1][0])<.62: o.parent=trunk; o.matrix_parent_inverse=trunk.matrix_world.inverted()
    return only(o,*m) if m else o
def pbr(name,col,met,rough,alpha=1,ior=1.5):
    m=D.materials.new(name); m.use_nodes=True; p=m.node_tree.nodes["Principled BSDF"].inputs; p["Base Color"].default_value=(*col,1); p["Metallic"].default_value=met; p["Roughness"].default_value=rough; p["Alpha"].default_value=alpha; p["IOR"].default_value=ior; return m
def kind(n): return n[3:].rsplit("_",1)[0]
pearl,chrome=D.materials["pearl"],D.materials["chrome"]
silver=pbr("silver22",(.45,.46,.49),.3,.2,1,2); black=pbr("black22",(.008,.008,.009),0,.12); matt=pbr("matt22",(.006,.006,.007),0,.5); blue=D.materials["blue"]
# what makes way
for o in rig:
    l,h=box(o); n=o.name; m=o.material_slots[0].material.name if o.material_slots else ""
    if n.startswith(("GN_PARTS_v02_VEZEL_RS_Parts_shell_17","GN_PARTS_v02_VEZEL_RS_Parts_shell_40","GN_PARTS_v02_VEZEL_RS_Parts_shell_28","GN_PARTS_v02_VEZEL_RS_Parts_shell_36","GN_PARTS_v02_VEZEL_RS_Parts_shell_78","LOGO_FRONT","Object001_chrome","Plane002_blue","shell_120_BFRed","Object057_carpaint","pasted___shell_carpaint","polySurface159_carpaint","Blocker_B_Pillar_L_Black_dark_0.018")): only(o,"rs25")
    elif l[1]>1.72 and l[2]>.69 and h[2]<.84 and m!="pearl" and not n.startswith(("Blocker","pasted__polySurface188")): only(o,"rs25")
    elif n.startswith(("GN_PARTS_v02_VEZEL_RS_Parts_shell_4_","pasted__GN_v01_RS_Parts_shell_2_")): only(o,"rs25","rs22") # the RS at the back
# the name at the back as the real car has it, for all of them
for o in D.objects:
    if o.type=="FONT" and o.data.body=="HR-V" and o.data.size<.05: o.hide_render=True
for n in E:
    if kind(n)=="Chrome1" and B[n][0][1]>2.05 and .43<B[n][0][0]<.55 and .47<B[n][0][2]<.51: add(n).material_slots[0].material=chrome; print("NAME",n)
# front: the older bumper, as the edge of the newer one is only meant to be seen under its frame, and the grille
new=("el22","rs22")
for n in E:
    if kind(n)=="Platinum_White_Pearl" and B[n][0][1]<-2.0 and B[n][0][2]<.3: print("BUMPER",n,B[n]); bumper=add(n,*new); bumper.material_slots[0].material=pearl
# it is up to 25 mm narrower than this body where it meets the fender and the wheel arch: its edge goes where the edge of the newer one is,
# and what lies within 25 cm goes along, less and less. Both sides are worked out as one
def outline(o): # the longest open edge, as points in order
    adj={}
    for (a,b),c in __import__("collections").Counter(k for p in o.data.polygons for k in p.edge_keys).items():
        if c==1: adj.setdefault(a,[]).append(b); adj.setdefault(b,[]).append(a)
    best=[]
    while adj:
        a=next(iter(adj)); l=[a]; nx=adj.pop(a)
        while nx:=[k for k in nx if k in adj]: l.append(nx[0]); nx=adj.pop(nx[0])
        if len(l)>len(best): best=l
    return np.array([(o.matrix_world@o.data.vertices[i].co)[:] for i in best])
old=np.concatenate([outline(D.objects[x])*(s_,1,1) for x,s_ in(("Object057_carpaint_0",1),("pasted___shell_carpaint_0",-1))])
E_=outline(bumper); E_=np.concatenate([E_,E_[:1]]); L=np.r_[0,np.cumsum(np.linalg.norm(np.diff(E_,axis=0),axis=1))]; at=np.arange(0,L[-1],.003); edge=np.stack([np.interp(at,L,E_[:,k]) for k in range(3)],1); edge=edge[edge[:,0]>.55]
A=old[(old[:,0]>.8)&(old[:,1]>-1.77)&(old[:,2]>.12)&(old[:,2]<.482)]; A=A[np.argsort(A[:,2])]; go=np.zeros_like(edge)
for i,p in enumerate(edge):
    if p[1]>-1.77 and p[2]<.478: go[i]=(.883 if p[2]>.41 else np.interp(p[2],A[:,2],A[:,0]))-p[0]+.001,min(.012,np.interp(p[2],A[:,2],A[:,1])-p[1]),0; go[i]*=np.clip((p[2]-.12)/.1,0,1) # the arch, whose trim hides the rest
    elif p[2]>.47 and p[1]>-1.81: q=old[np.argmin(((old-p)**2).sum(1))]+np.array((-.22,.52,.82))*.003; go[i]=(q-p)*np.clip((p[1]+1.81)/.04,0,1) # the fender
k=np.exp(-np.arange(-9,10)**2/18.); pad=np.pad(go,((9,9),(0,0)),"edge"); go=np.stack([np.convolve(pad[:,c],k/k.sum(),"valid") for c in range(3)],1)
for v in bumper.data.vertices:
    p=np.array((bumper.matrix_world@v.co)[:]); side=np.array((-1 if p[0]<0 else 1,1,1)); d=np.linalg.norm(edge-p*side,axis=1); near=d.min()
    if near<.25: w=(d+.0015)**-3.; t=1-near/.25; v.co=bumper.matrix_world.inverted()@Vector(p+(w@go/w.sum())*side*t*t*(3-2*t))
bumper.data.update(); print("EDGE22 moved up to",np.abs(go).max(0))
slats=[]
for n in E:
    l,h=B[n]; k=kind(n)
    if not(h[1]<-1.95 and l[2]>.32 and h[2]<.68) or k in("HeadLightsBase","HeadLightsGlass","DRLs","BlackChrome"): continue
    bar=k=="Chrome1" and h[0]>.3 and l[2]<.58
    o=add(n,"el22") if bar else add(n,*new); o.material_slots[0].material={"Chrome1":silver if bar else chrome,"Platinum_White_Pearl":pearl,"BlueBadges":blue,"Grille2":matt}.get(k,black)
    if bar: slats.append(o)
# RS 2022, measured on photos: eleven rows of chrome blocks, every other row half a step aside, growing towards the sides and gathering
# towards the bottom. The face has a ridge under the third row: above it leans back, below it draws in
V=np.concatenate([np.array([v.co[:] for v in o.data.vertices]) for o in slats]); key=np.round(V[:,[0,2]]/.03).astype(int); front={}
for k,v in zip(map(tuple,key),V):
    if k not in front or v[1]<front[k][1]: front[k]=v
F=np.array(list(front.values())); fit=lambda x,z: np.stack([np.ones_like(x),x*x,z,z*z,x**4],-1); co=np.linalg.lstsq(fit(F[:,0],F[:,2]),F[:,1],rcond=None)[0]; print("FIT22",np.abs(fit(F[:,0],F[:,2])@co-F[:,1]).max())
RIDGE=.532
def surf(x,z): d=z-RIDGE; return float(fit(np.float64(x),np.float64(.5))@co)-.002+(.68*d if d>0 else -.24*d)
ROWS=[(.579,(0,189,364,539,712,896,1094)),(.559,(309,479,659,854,1050,1284)),(.542,(419,609,799,999,1214)),(.5205,(334,519,709,909,1119,1369)),(.499,(409,589,784,984,1209)),(.478,(309,484,664,854,1059,1299)),
      (.4575,(379,549,729,924,1139)),(.436,(279,444,619,794,994,1224)),(.4155,(0,179,344,504,679,859,1064)),(.3955,(89,249,409,569,734,929,1139)),(.377,(0,159,309,464,624,794,994))]
FAN=[(.377,.77),(.3955,.80),(.4155,.84),(.436,.875),(.4575,.905),(.478,.94),(.499,.97),(.5205,1),(.542,.987),(.559,.93),(.579,.88)]
fan=lambda z: float(np.interp(z,*zip(*FAN)))
P=[(v.co.x,v.co.z) for v in E["EL_Grille2_1"].data.vertices]; hull=[Vector(P[i]) for i in convex_hull_2d(P)]
def inside(x,z): # how far from the edge of the opening
    sg=[]
    for p,q in zip(hull,hull[1:]+hull[:1]): e=q-p; sg.append((e.x*(z-p.y)-e.y*(x-p.x))/e.length)
    return max(min(sg),-max(sg))
def mesh(name,bm,mat,*m): bmesh.ops.recalc_face_normals(bm,faces=bm.faces); me=D.meshes.new(name); bm.to_mesh(me); me.materials.append(mat); o=D.objects.new(name,me); S.collection.objects.link(o); return only(o,*m)
rim_,deep=bmesh.new(),bmesh.new(); g=.006 # a smooth frame along the edge, and the dark behind the blocks
def depth(x,z): d=inside(x,z); return .004+.012*min(1,max(0,(d-.018)/.010))
for i in range(-86,86):
    for j in range(48):
        x,z=i*g,.32+j*g; d=inside(x+g/2,z+g/2)
        if d<-.008: continue
        t=rim_ if d<.030 else deep; t.faces.new([t.verts.new((a,surf(a,c)+depth(a,c),c)) for a,c in ((x,z),(x+g,z),(x+g,z+g),(x,z+g))])
for t,n,m in ((rim_,"frame22",black),(deep,"behind22",matt)):
    bmesh.ops.remove_doubles(t,verts=t.verts,dist=1e-5); o=mesh(n,t,m,"rs22")
    for p in o.data.polygons: p.use_smooth=True
bm=bmesh.new(); light_,sky=pbr("blocks22",(.60,.59,.56),.30,.16,1,2.2),pbr("blocks22up",(.17,.18,.20),.6,.12,1,2.2)
for z,us in ROWS:
    lean=(fan(z+.008)-fan(z-.008))/.016/fan(z)
    for x in sorted({s_*u/3220 for u in us for s_ in (-1,1)}):
        if abs(x-.284)<.062 and .385<z<.405: continue # RS
        w=.0186+.0165*min(1,abs(x)/.425); h=(.0098 if z>RIDGE else .0122)*(1+.15*abs(x)/.425); v=[]
        for k in (0,1):
            for sx,sz in ((-1,-1),(1,-1),(1,1),(-1,1)):
                r=1-.10*k; c=z+sz*h/2*r; a=x+sx*w/2*r+x*lean*(c-z); v.append(bm.verts.new((a,surf(a,c)+(.014 if k==0 else -.003),c)))
        for f in ((4,5,6,7),(0,1,5,4),(1,2,6,5),(2,3,7,6),(3,0,4,7)): bm.faces.new([v[a] for a in f]).material_index=int(z>RIDGE)
print("BLOCKS",len(bm.faces)//5); o=mesh("blocks22",bm,light_,"rs22"); o.data.materials.append(sky); b=o.modifiers.new("b","BEVEL"); b.width=.0014; b.segments=2
for o in rig: # its RS is smaller and sits lower
    if o.name.startswith(("GN_PARTS_v02_VEZEL_RS_Parts_shell_28","GN_PARTS_v02_VEZEL_RS_Parts_shell_36","GN_PARTS_v02_VEZEL_RS_Parts_shell_78")):
        c=o.copy(); c.data=o.data.copy(); S.collection.objects.link(c); mw=o.matrix_world.copy(); old=Vector((.362,-2.152,.491)); new_=Vector((.284,surf(.284,.399)-.004,.399))
        for v in c.data.vertices: p=(mw@v.co-old)*.8; v.co=mw.inverted()@(p+new_)
        only(c,"rs22")
# tail lamps: the same shape twice, clear for the EL and smoked for the RS
T={"el22":{"BrakeLightsGlass":pbr("glass_el",(.02,.02,.02),0,.03,.35),"RedMain":pbr("red_el",(.45,.006,.008),0,.15),"DarkRed":pbr("dred_el",(.2,0,0),0,.3),"DRLs":pbr("seg_el",(.62,.62,.64),0,.25),"Chrome1":chrome,"BlueBadges":blue,"Grille1":black,"BlackTrims1":black,"BlackChrome":black,"BrakeLightsBase":pbr("base_el",(.02,.02,.022),0,.25)},
   "rs22":{"BrakeLightsGlass":pbr("glass_rs",(.004,.004,.005),0,.03,.72),"RedMain":pbr("red_rs",(.16,.003,.004),0,.2),"DarkRed":pbr("dred_rs",(.05,0,0),0,.3),"DRLs":pbr("seg_rs",(.16,.16,.17),0,.25),"Chrome1":pbr("dark_chrome",(.12,.12,.13),1,.2),"BlueBadges":blue,"Grille1":black,"BlackTrims1":black,"BlackChrome":black,"BrakeLightsBase":pbr("base_rs",(.008,.008,.009),0,.25)}}
c=0
for n in list(E):
    l,h=B[n]; k=kind(n)
    if not(l[1]>1.72 and l[2]>.70 and h[2]<.86) or k=="Platinum_White_Pearl": continue
    logo=n=="EL_Chrome1_1" or k in("BlueBadges","Grille1")
    o=add(n,*new) if logo else add(n,"el22"); c+=1
    if logo: o.material_slots[0].material=T["el22"][k]; continue
    r=o.copy(); r.data=o.data.copy(); S.collection.objects.link(r); r.name=n.replace("EL_","RS_"); only(r,"rs22"); o.material_slots[0].material=T["el22"][k]; r.material_slots[0].material=T["rs22"][k]
print("TAIL22",c)
# the same wheels, black all over, for the RS 2022
dull=pbr("rim_dull",(.06,.06,.064),.45,.36)
for o in rig:
    if o.material_slots and o.material_slots[0].material.name=="rim_metal": c=o.copy(); c.data=o.data.copy(); S.collection.objects.link(c); c.material_slots[0].material=dull; only(c,"rs22"); only(o,"rs25","el22"); print("RIM",o.name)
for o in E.values():
    if not o.users_collection: D.objects.remove(o)
bpy.ops.wm.save_as_mainfile(filepath=out)
