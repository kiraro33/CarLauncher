# car.blend -> rig.blend: parts grouped under a hinge each, colours of the owner's car, own grille and plate
import bpy,bmesh,math,sys
from mathutils import Vector
from mathutils.bvhtree import BVHTree
out=sys.argv[-1]; S=bpy.context.scene; D=bpy.data
meshes=[o for o in D.objects if o.type=="MESH"]
for o in meshes:
    m=o.matrix_world.copy(); o.parent=None; o.matrix_world=m
for o in [o for o in D.objects if o.type!="MESH"]: D.objects.remove(o)
bpy.ops.object.select_all(action="DESELECT")
for o in meshes: o.select_set(True)
bpy.context.view_layer.objects.active=meshes[0]
bpy.ops.object.make_single_user(object=True,obdata=True); bpy.ops.object.transform_apply(location=True,rotation=True,scale=True)
def box(o):
    c=[Vector(v) for v in o.bound_box]; return [min(v[i] for v in c) for i in range(3)],[max(v[i] for v in c) for i in range(3)]
# pieces that reach over more than one door come apart first
split="shell_0_black polySurface42 polySurface77 polySurface82 polySurface83 polySurface85 Blocker_B Blocker_Body pPlane8 GN_PARTS_v02_VEZEL_RS_Parts_shell_96 GN_PARTS_v02_VEZEL_RS_Parts_shell_114 GN_PARTS_v02_VEZEL_RS_Parts_shell_21 GN_PARTS_v02_VEZEL_RS_Parts_shell_71 GN_PARTS_v02_VEZEL_RS_Parts_shell_46 GN_PARTS_v02_VEZEL_RS_Parts_shell_99 Floor_Window_I Object002 polySurface170 GN_v01_shell_119 GN_v01_shell_122 pasted__polySurface188 vezel_tire_rear_brake_inner.001 polySurface140 polySurface120 polySurface122 polySurface192 polySurface222 polySurface193 polySurface145 polySurface144".split()
bpy.ops.object.select_all(action="DESELECT")
for o in D.objects:
    if any(o.name.startswith(s) for s in split): o.select_set(True); bpy.context.view_layer.objects.active=o
bpy.ops.object.mode_set(mode="EDIT"); bpy.ops.mesh.select_all(action="SELECT"); bpy.ops.mesh.remove_doubles(threshold=1e-5); bpy.ops.mesh.separate(type="LOOSE"); bpy.ops.object.mode_set(mode="OBJECT")
objs=[o for o in D.objects if o.type=="MESH"]; print("objects",len(objs))
def inside(b,lo,hi): return all(b[0][i]>=lo[i] and b[1][i]<=hi[i] for i in range(3))
def group(o):
    b=box(o); g=.02
    for side,s in (("R",-1),("L",1)):
        x=(-1.1,-.6) if s<0 else (.6,1.1)
        if inside(b,(x[0],-.9-g,-.02),(x[1],.36+g,1.24)): return "F"+side
        if inside(b,(x[0],.2,-.02),(x[1],1.31+g,1.24)): return "R"+side
    if o.name.startswith("shell_0_black"):
        print("CLAD",o.name,[[round(v,2) for v in c] for c in b])
    if o.name.startswith("shell_110_BFRed"): return "HOOD"
    if inside(b,(-.66,1.27,.36),(.66,2.17,1.27)) and not o.name.startswith(("Object05","GN_PARTS_v02_seat")): return "TRUNK"
    if any(o.name.startswith(n) for n in W): return None
W=[]
hinge={"FR":((-.80,-.80,0),"z"),"FL":((.80,-.80,0),"z"),"RR":((-.82,.33,0),"z"),"RL":((.82,.33,0),"z"),"HOOD":((0,-.96,.80),"x"),"TRUNK":((0,1.33,1.23),"x")}
E={}
for k,(p,ax) in hinge.items():
    e=D.objects.new("H_"+k,None); S.collection.objects.link(e); e.location=p; E[k]=e
for k,(x,y) in {"WFR":(-.76,-1.2836),"WFL":(.76,-1.2836),"WRR":(-.76,1.327),"WRL":(.76,1.327)}.items():
    e=D.objects.new("H_"+k,None); S.collection.objects.link(e); e.location=(x,y,.0732); E[k]=e
bpy.context.view_layer.update()
rims=("rim_black","rim_metal","Material_29","Material_30")
cnt={}
for o in objs:
    b=box(o); g=group(o); mat=o.material_slots[0].material.name if o.material_slots else ""
    cx,cy=(b[0][0]+b[1][0])/2,(b[0][1]+b[1][1])/2
    for w in ("WFR","WFL","WRR","WRL"):
        p=E[w].location
        if abs(cx)>.62 and abs(cy-p.y)<.36 and p.x*cx>0 and b[0][2]>-.3 and b[1][2]<.45 and b[1][1]-b[0][1]<.75 and abs(b[1][0])<.9 and mat not in("caliper","Material_37","carpaint","chrome_x") and not o.name.startswith(("Object06","Object07","Box","Object032","Object040","Object042","Object043","Object045","Object044","pasted__","polySurface42","pPlane","GN_","Object039","Object041")): g=w
    if g:
        o.parent=E[g]; o.matrix_parent_inverse=E[g].matrix_world.inverted(); cnt.setdefault(g,[]).append(o.name[:34])
for k,v in cnt.items(): print("GRP",k,len(v),v[:40])
# colours
M=D.materials
def pbr(name,col,met,rough,coat=0):
    m=M.new(name); m.use_nodes=True; p=m.node_tree.nodes["Principled BSDF"]; p.inputs["Base Color"].default_value=(*col,1); p.inputs["Metallic"].default_value=met; p.inputs["Roughness"].default_value=rough; p.inputs["Coat Weight"].default_value=coat; p.inputs["Coat Roughness"].default_value=.03; return m
white=pbr("pearl",(.80,.81,.83),0,.28,1); dash=pbr("dash",(.42,.43,.46),0,.25); plate=pbr("plate",(.8,.8,.8),0,.5); ink=pbr("ink",(.02,.02,.025),0,.5)
for o in objs:
    n=o.name; mt=o.material_slots[0].material if o.material_slots else None
    if mt and (mt.name=="carpaint" or n.startswith(("pasted__shell_123","pasted__shell_125"))) or n.startswith("GN_PARTS_v02_VEZEL_RS_Parts_shell_114_black_gloss"): 
        if n.startswith("GN_PARTS_v02_VEZEL_RS_Parts_shell_114") and box(o)[1][2]<.85: continue
        for s in o.material_slots: s.material=white
# the owner's grille: rows of short dashes on black instead of the slats of the newer model
deps=bpy.context.evaluated_depsgraph_get()
def find(n): return next(o for o in D.objects if o.name.startswith(n))
for n in ("Object001_chrome","GN_PARTS_v02_VEZEL_RS_Parts_shell_40"): 
    o=find(n); print("GRILLE",n,box(o),[s.material.name for s in o.material_slots])
import numpy as np
from mathutils.geometry import convex_hull_2d
back=find("GN_PARTS_v02_VEZEL_RS_Parts_shell_17"); slats=find("Object001_chrome")
back.hide_render=slats.hide_render=True
V=np.array([v.co[:] for v in slats.data.vertices]); key=np.round(V[:,[0,2]]/.04).astype(int); front={}
for k,v in zip(map(tuple,key),V):
    if k not in front or v[1]<front[k][1]: front[k]=v
F=np.array(list(front.values())); X,Y,Z=F[:,0],F[:,1],F[:,2]
A=np.stack([np.ones_like(X),X*X,Z,X**4],1); co=np.linalg.lstsq(A,Y,rcond=None)[0]; print("GRILLE fit",co,np.abs(A@co-Y).max())
surf=lambda x,z: float(co@np.array([1,x*x,z,x**4]))-.008
pts=[(v.co.x,v.co.z) for v in back.data.vertices]; hull=[Vector(pts[i]) for i in convex_hull_2d(pts)]
def within(x,z,m=0):
    sg=[]
    for i in range(len(hull)):
        p,q=hull[i],hull[(i+1)%len(hull)]; e=q-p; sg.append((e.x*(z-p.y)-e.y*(x-p.x))/e.length)
    return min(sg)>m or max(sg)<-m
bm=bmesh.new(); g=.012 # the black sheet behind
for i in range(-40,40):
    for j in range(20):
        x,z=i*g,.37+j*g
        if within(x+g/2,z+g/2,-.004): bm.faces.new([bm.verts.new((a,surf(a,c)+.012,c)) for a,c in ((x,z),(x+g,z),(x+g,z+g),(x,z+g))])
m=D.meshes.new("sheet"); bm.to_mesh(m); o=D.objects.new("sheet",m); m.materials.append(pbr("sheet",(.004,.004,.005),0,.35)); S.collection.objects.link(o)
bm=bmesh.new(); rows=10
for j in range(rows):
    z=.388+j*(.572-.388)/(rows-1)
    for i in range(-10,11):
        x=(i+(j%2)*.5)*.046
        if not within(x,z,.012) or (abs(x)<.082 and z>.452) or (.29<x<.43 and .465<z<.515): continue
        t=Vector((.01,surf(x+.005,z)-surf(x-.005,z),0)).normalized(); c=Vector((x,surf(x,z),z)); up=Vector((0,.15,1)).normalized(); w,h,d=.0150,.0048,.006
        n=t.cross(up).normalized(); n=n if n.y<0 else -n
        v=[bm.verts.new(c+t*sx*w*(1 if sz>0 else .78)+up*sz*h+n*d*k) for k in (0,1) for sx,sz in ((-1,-1),(1,-1),(1,1),(-1,1))]
        for f in ((4,5,6,7),(0,1,5,4),(1,2,6,5),(2,3,7,6),(3,0,4,7)): bm.faces.new([v[a] for a in f])
bmesh.ops.recalc_face_normals(bm,faces=bm.faces)
m=D.meshes.new("dashes"); bm.to_mesh(m); print("dashes",len(m.polygons)//5); o=D.objects.new("dashes",m); m.materials.append(dash); S.collection.objects.link(o)
# a plate that says HR-V, never the real number
bpy.ops.mesh.primitive_cube_add(size=1,location=(0,-2.212,.305)); p=bpy.context.object; p.scale=(.34,.012,.115); p.name="plate"; p.data.materials.append(plate)
bv=p.modifiers.new("b","BEVEL"); bv.width=.004
def text(t,size,z,mat):
    c=D.curves.new(t,"FONT"); c.body=t; c.size=size; c.align_x="CENTER"; c.align_y="CENTER"; c.extrude=.001; c.offset=.0016 if size>.05 else .0003; o=D.objects.new("txt",c); S.collection.objects.link(o); o.location=(0,-2.2195,z); o.rotation_euler=(math.pi/2,0,0); c.materials.append(mat)
text("HR-V",.082,.316,ink); text("e:HEV",.026,.265,ink)
import os; sys.path.insert(0,os.path.dirname(os.path.abspath(__file__))); import engine; engine.build(); bpy.context.view_layer.update()
bpy.ops.wm.save_as_mainfile(filepath=out)
