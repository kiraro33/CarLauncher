import bpy,json,math
from mathutils import Vector,Matrix
from bpy_extras.object_utils import world_to_camera_view
S=bpy.context.scene; D=bpy.data; W,H=900,600
CAR=json.loads(S.get("car","null")) # what a car of its own brings along, see altis.py; none for the HR-Vs
def light(loc,to,size,power,col=(1,1,1),spec=1.0,rim=False):
    l=D.lights.new("a","AREA"); l.shape="RECTANGLE"; l.size,l.size_y=size; l.energy=power; l.color=col; l.specular_factor=spec
    o=D.objects.new("rim" if rim else "key",l); S.collection.objects.link(o); o.location=loc; o.rotation_euler=(Vector(to)-Vector(loc)).to_track_quat("-Z","Y").to_euler(); return o
def studio():
    S.render.engine="BLENDER_EEVEE"; S.render.film_transparent=True; S.view_settings.view_transform="AgX"; S.view_settings.look="AgX - Medium High Contrast"
    S.eevee.taa_render_samples=64; S.eevee.use_raytracing=True
    w=D.worlds.new("w"); S.world=w; w.use_nodes=True; bg=w.node_tree.nodes["Background"]; bg.inputs[0].default_value=(.10,.11,.14,1); bg.inputs[1].default_value=.5
    light((0,.6,4.6),(0,0,0),(2.2,5.5),230); light((-7,-1.5,2.0),(0,0,.4),(6,1.3),210); light((-1.5,-8,3.6),(0,-1,.4),(5,1.2),230,spec=.6); light((6,-3,2.5),(0,-1,.6),(3,2),120)
    for m in D.materials:
        if m.name in("windows_glass","widowsglass_int"): 
            p=m.node_tree.nodes.get("Principled BSDF"); p.inputs["Specular IOR Level"].default_value=.06; p.inputs["Roughness"].default_value=.12
            if m.name=="windows_glass": p.inputs["Alpha"].default_value=.86
def camera():
    c=D.cameras.new("c"); o=D.objects.new("c",c); S.collection.objects.link(o); S.camera=o
    loc,to=(-4.5,-7.5,1.55),(-.1,-.1,.45); c.lens=50; o.location=loc; o.rotation_euler=(Vector(to)-Vector(loc)).to_track_quat("-Z","Y").to_euler()
    S.render.resolution_x,S.render.resolution_y=W*2,H*2; bpy.context.view_layer.update()
    if CAR: c.lens,c.shift_x,c.shift_y=CAR["camera"]; bpy.context.view_layer.update(); return o # the same camera, so the same road
    # fit: closed car from x 92 to 886, tyres down to 584
    P=[o_.matrix_world@v.co for o_ in D.objects if o_.type=="MESH" and not o_.hide_render for v in list(o_.data.vertices)[::7]]
    def ext():
        q=[world_to_camera_view(S,o,p) for p in P]; return min(v.x for v in q)*W,max(v.x for v in q)*W,(1-max(v.y for v in q))*H,(1-min(v.y for v in q))*H
    a=ext(); c.lens*=(886-92)/(a[1]-a[0]); bpy.context.view_layer.update(); a=ext(); c.shift_x+=((a[0]+a[1])/2-(92+886)/2)/W; c.shift_y-=(a[3]-584)/W*-1*-1; bpy.context.view_layer.update(); print("FIT",[round(v,1) for v in ext()],c.lens)
    return o
def px(p): v=world_to_camera_view(S,S.camera,Vector(p)); return v.x*W,(1-v.y)*H
def op(**k):
    for n in ("FR","FL","RR","RL","HOOD","TRUNK"):
        e=D.objects["H_"+n]; v=k.get(n,0); s=1 if n.endswith("R") else -1
        e.rotation_euler=(0,0,math.radians((58 if n[0]=="F" else 50)*v*s)) if len(n)==2 else (math.radians(({"HOOD":-45,"TRUNK":70}[n])*v),0,0)
def shot(f): S.render.filepath=f; bpy.ops.render.render(write_still=True)
def emit(names,col,power,side=0):
    """gives the named parts a lamp material; returns an undo"""
    m=D.materials.new("lamp"); m.use_nodes=True; n=m.node_tree.nodes; n.clear(); e=n.new("ShaderNodeEmission"); o=n.new("ShaderNodeOutputMaterial"); m.node_tree.links.new(e.outputs[0],o.inputs[0]); e.inputs[0].default_value=(*col,1); e.inputs[1].default_value=power
    old=[]
    for ob in D.objects:
        if ob.type=="MESH" and any(ob.name.startswith(x) for x in names): old.append((ob,ob.material_slots[0].material)); ob.material_slots[0].material=m
    return lambda: [setattr(ob.material_slots[0],"material",x) for ob,x in old]
def model(name): # shows the parts of one model
    for o in D.objects:
        if "only" in o: o.hide_render=name not in o["only"].split()
