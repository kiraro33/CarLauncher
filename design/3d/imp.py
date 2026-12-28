import bpy,sys,time
from mathutils import Vector
t=time.time(); src,out=sys.argv[sys.argv.index("--")+1:][:2]
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=src)
print("imported",round(time.time()-t)); 
for o in sorted((o for o in bpy.data.objects if o.type=="MESH"),key=lambda o:-len(o.data.polygons)):
    b=[o.matrix_world@Vector(c) for c in o.bound_box]; lo=[round(min(v[i] for v in b),2) for i in range(3)]; hi=[round(max(v[i] for v in b),2) for i in range(3)]
    print("OBJ|%s|%s|%d|%s|%s"%(o.name,o.parent.name if o.parent else "",len(o.data.polygons),lo,hi))
bpy.ops.wm.save_as_mainfile(filepath=out,compress=False); print("saved",round(time.time()-t))
