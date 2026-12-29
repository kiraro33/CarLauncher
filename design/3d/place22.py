# car.blend of the EL -> el.blend: placed on the wheels of the 2025 car, loose pieces apart, one object per piece kind
import bpy,sys,bmesh
from mathutils import Vector,Matrix
import numpy as np
out=sys.argv[-1]; D=bpy.data; S=bpy.context.scene
ob=[o for o in D.objects if o.type=="MESH"]
for o in ob: m=o.matrix_world.copy(); o.parent=None; o.data.transform(m); o.matrix_world=Matrix()
for o in [o for o in D.objects if o.type!="MESH"]: D.objects.remove(o)
T=np.concatenate([np.array([v.co[:] for v in o.data.vertices]) for o in ob if "Tires" in o.material_slots[0].material.name])
my=(T[:,1].min()+T[:,1].max())/2; f,r=T[T[:,1]<my],T[T[:,1]>my]; mid=lambda a:(a.min(0)+a.max(0))/2; F,R=mid(f),mid(r); print("AXLES",F,R)
s=(1.327+1.2836)/(R[1]-F[1]); print("SCALE",s)
t=Matrix.Translation((0,-1.2836,.0732))@Matrix.Scale(s,4)@Matrix.Translation((-F[0],-F[1],-(F[2]+R[2])/2))
by={}
for o in ob: o.data.transform(t); by.setdefault(o.material_slots[0].material.name.replace("M_2022_Honda_HR_V_eHEV_",""),[]).append(o)
for k,l in by.items():
    bpy.ops.object.select_all(action="DESELECT")
    for o in l: o.select_set(True)
    bpy.context.view_layer.objects.active=l[0]
    if len(l)>1: bpy.ops.object.join()
    o=l[0]; bpy.ops.object.mode_set(mode="EDIT"); bpy.ops.mesh.select_all(action="SELECT"); bpy.ops.mesh.remove_doubles(threshold=2e-5); bpy.ops.mesh.separate(type="LOOSE"); bpy.ops.object.mode_set(mode="OBJECT")
    for i,p in enumerate(sorted(bpy.context.selected_objects,key=lambda p:-len(p.data.polygons))):
        p.name=f"EL_{k}_{i}"; b=np.array([v.co[:] for v in p.data.vertices]); a,c=b.min(0),b.max(0)
        if len(p.data.polygons)>30 or k in("Grille1","Grille2","Philippine_License_Plate_Recovered"): print("PIECE",p.name,len(p.data.polygons),a.round(3).tolist(),c.round(3).tolist())
bpy.ops.wm.save_as_mainfile(filepath=out)
