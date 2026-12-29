# car.blend -> rig.blend: parts grouped under a hinge each, colours of the owner's car, own plate
import bpy,bmesh,math,sys
from mathutils import Vector,Matrix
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
white=pbr("pearl",(.80,.81,.83),0,.28,1); plate=pbr("plate",(.8,.8,.8),0,.5); ink=pbr("ink",(.02,.02,.025),0,.5)
for o in objs:
    n=o.name; mt=o.material_slots[0].material if o.material_slots else None
    if mt and (mt.name=="carpaint" or n.startswith(("pasted__shell_123","pasted__shell_125"))) or n.startswith("GN_PARTS_v02_VEZEL_RS_Parts_shell_114_black_gloss"): 
        if n.startswith("GN_PARTS_v02_VEZEL_RS_Parts_shell_114") and box(o)[1][2]<.85: continue
        for s in o.material_slots: s.material=white
def find(n): return next(o for o in D.objects if o.name.startswith(n))
# chrome mirrors the dark around the car, so the slats of the grille get some grey of their own
slats=pbr("slats",(.24,.25,.27),0,.2); slats.node_tree.nodes["Principled BSDF"].inputs["IOR"].default_value=2.2; find("Object001_chrome").material_slots[0].material=slats
# a plate that says HR-V, never the real number
bpy.ops.mesh.primitive_cube_add(size=1,location=(0,-2.212,.305)); p=bpy.context.object; p.scale=(.34,.012,.115); p.name="plate"; p.data.materials.append(plate)
bv=p.modifiers.new("b","BEVEL"); bv.width=.004
def text(t,size,z,mat):
    c=D.curves.new(t,"FONT"); c.body=t; c.size=size; c.align_x="CENTER"; c.align_y="CENTER"; c.extrude=.001; c.offset=.0016 if size>.05 else .0003; o=D.objects.new("txt",c); S.collection.objects.link(o); o.location=(0,-2.2195,z); o.rotation_euler=(math.pi/2,0,0); c.materials.append(mat)
text("HR-V",.082,.316,ink); text("e:HEV",.026,.265,ink)
# the same at the back, where the model has the plate and the name of the Japanese car
def behind(t,size,up,mat,o,x=0): # text on the outer face of o, [up] metres over its middle
    f=max((f for f in o.data.polygons if f.normal.y>.3),key=lambda f:f.area); n=f.normal.normalized(); r=Vector((-1,0,0)); u=n.cross(r).normalized()
    b=box(o); c=Vector(((b[0][0]+b[1][0])/2,f.center.y,f.center.z))+u*(up+((b[0][2]+b[1][2])/2-f.center.z)/u.z)+r*x+n*.002
    k=D.curves.new(t,"FONT"); k.body=t; k.size=size; k.align_x=k.align_y="CENTER"; k.extrude=.001; k.offset=.0016 if size>.05 else .0003; e=D.objects.new("txt",k); S.collection.objects.link(e); k.materials.append(mat)
    m=Matrix.Identity(4); m.col[0][:3]=r; m.col[1][:3]=u; m.col[2][:3]=n; m.col[3][:3]=c; e.matrix_world=m; bpy.context.view_layer.update()
    e.parent=E["TRUNK"]; e.matrix_parent_inverse=E["TRUNK"].matrix_world.inverted()
old=find("GN_v01_pCube_Fr_Hev"); old.data.materials.clear(); old.data.materials.append(plate); behind("HR-V",.082,.011,ink,old); behind("e:HEV",.026,-.04,ink,old)
name=find("LOGO_VEZEL"); name.hide_render=True; behind("HR-V",.034,0,pbr("letters",(.7,.71,.73),1,.15),name)
import os; sys.path.insert(0,os.path.dirname(os.path.abspath(__file__))); import engine; engine.build(); bpy.context.view_layer.update()
bpy.ops.wm.save_as_mainfile(filepath=out)
