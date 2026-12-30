# car.blend of the Corolla -> altis.blend: colours, plates, doors and boot lid on hinges, wheels that turn, on the wheels of the HR-V so that the
# camera and the road of the app fit. What a whole other car needs in export.py is kept in the scene as "car". usage: car.blend -- altis.blend
import bpy,bmesh,json,math,sys
import numpy as np
from mathutils import Vector,Matrix
out=sys.argv[-1]; D=bpy.data; S=bpy.context.scene; M=D.materials; P="corolla_e180_"
def set_(m,col,met,rough,coat=0,alpha=1):
    p=m.node_tree.nodes["Principled BSDF"].inputs
    for k in("Base Color","Metallic","Roughness","Alpha"):
        for l in list(p[k].links): m.node_tree.links.remove(l)
    p["Base Color"].default_value=(*col,1); p["Metallic"].default_value=met; p["Roughness"].default_value=rough; p["Coat Weight"].default_value=coat; p["Coat Roughness"].default_value=.03; p["Alpha"].default_value=alpha; return m
def like(m,name,*a): c=M[m].copy(); c.name=name; return set_(c,*a)
paint=M["main_paint.001"]; paint.name="pearl"; set_(paint,(.80,.81,.83),0,.28,1)
for n in paint.node_tree.nodes:
    if n.type=="NORMAL_MAP": n.inputs["Strength"].default_value=1.6 # the gaps between the panels are in it
set_(M["main_paint"],(.62,.63,.65),1,.16); dark=set_(M["plastic1"],(.012,.012,.013),0,.35); set_(M["Material.004"],(.01,.01,.012),0,.08).name="windows_glass"
set_(M["Material.014"],(.30,.12,.015),0,.25); line=M["Material.008"]; plate=set_(M["Material.010"],(.006,.006,.007),0,.3); letter=like("Material.010","letters",(.85,.86,.88),0,.4)
silver=like("main_paint","rim_silver",(.50,.51,.53),.65,.32)
for o in [o for o in D.objects if o.type=="MESH"]: # plain coordinates: metres, the front at -y
    w=o.matrix_world.copy(); o.parent=None; o.data.transform(w); o.matrix_world=Matrix()
for o in [o for o in D.objects if o.type!="MESH"]: D.objects.remove(o)
def swap(n,m): D.objects[P+n].material_slots[0].material=m
lens=like("klosz","lens",(.02,.02,.025),0,.02,0,.12); lens.surface_render_method="BLENDED"
swap("frontlights_plastic1_0",like("plastic1","lampbase",(.02,.02,.022),0,.45)); swap("wheels_main_paint_0",silver)
# what is painted inside the lower grille belongs in the dark: everything set back from the foremost point at that width
b=D.objects[P+"body_main_paint.001_0"]; V=np.array([v.co[:] for v in b.data.vertices]); V=V[(V[:,2]>.15)&(V[:,2]<.62)&(V[:,1]<-1.6)]; X=np.arange(0,.80,.08)
Y=np.array([V[(np.abs(V[:,0])>=x-.05)&(np.abs(V[:,0])<x+.09)][:,1].min(initial=9) for x in X]); Y=np.minimum.accumulate(Y[::-1])[::-1]; b.data.materials.append(dark)
for p in b.data.polygons:
    c=p.center
    if abs(c.x)<.60 and .22<c.z<.47 and c.y<-1.7 and c.y>np.interp(abs(c.x),X,Y)+.05+.12*abs(c.x): p.material_index=1
# which faces hang together, once corners in the same place count as one; the mesh itself is left as it is, with its own shading
def pieces(o):
    m=bmesh.new(); m.from_mesh(o.data); m.faces.ensure_lookup_table(); key={}; up=list(range(len(m.faces))); edge={}
    def top(k):
        while up[k]!=k: up[k]=up[up[k]]; k=up[k]
        return k
    for f in m.faces:
        for e in f.edges:
            q=tuple(sorted(tuple(int(round(c*5000)) for c in v.co) for v in e.verts)); edge.setdefault(q,[]).append((f.index,[v.co.copy() for v in e.verts]))
            if q in key: up[top(f.index)]=top(key[q])
            else: key[q]=f.index
    g={}
    for f in m.faces: g.setdefault(top(f.index),[]).append(f.index)
    r=[]
    for k,l in g.items():
        v=np.array([w.co[:] for i in l for w in m.faces[i].verts]); r.append((l,v.min(0),v.max(0),[x[0][1] for x in edge.values() if len(x)==1 and top(x[0][0])==k]))
    m.free(); return r
def group(n,k,l,h): # what moves together, or lights up together
    s="L" if l[0]+h[0]>0 else "R"; f="F" if l[1]<0 else "R"; lo,hi=min(abs(l[0]),abs(h[0])),max(abs(l[0]),abs(h[0])); one=l[0]*h[0]>0
    if "wheels" in n: return ("ARM" if "013" in n else "W")+f+s
    if "frontlights_klosz" in n and k==53: return "LENS"
    if "body_klosz" in n and k==58: return "FOG"
    if "frontlights_Material.014" in n: return "TURN"+s
    if "Material.005" in n and h[2]<.6: return "REFLECTOR"
    if any(q in n for q in("furniture","dashboard","belts","steering","carpet","frontlights")): return
    if l[1]>1.66 and l[2]>.55 and hi<.625 and "windows" not in n: return "TRUNK"
    if "Material.003" in n: return "BACK"+s
    if one and lo>.50 and l[2]>.2 and h[2]<1.34:
        if l[1]>-1.0 and h[1]<.27: return "F"+s
        if l[1]>.15 and h[1]<1.29: return "R"+s
s_=2.6106/2.5422; T=Matrix.Translation((0,-1.2836+1.2529*s_,-.275+.006*s_))@Matrix.Scale(s_,4) # wheelbase and road of the HR-V
H={}
for n,at in (("FR",(-.80,-.86,.6)),("FL",(.80,-.86,.6)),("RR",(-.81,.22,.6)),("RL",(.81,.22,.6)),("TRUNK",(0,1.72,1.0)),("HOOD",(0,-1.1,.9)),("WFR",(-.714,-1.2529,.3032)),("WFL",(.714,-1.2529,.3032)),("WRR",(-.714,1.2893,.3032)),("WRL",(.714,1.2893,.3032))):
    e=D.objects.new("H_"+n,None); S.collection.objects.link(e); e.location=T@Vector(at); H[n]=e
bpy.context.view_layer.update()
def join(o,g):
    if g in H: o.parent=H[g]; o.matrix_parent_inverse=H[g].matrix_world.inverted()
def gaps(edges,g,name): # a thin dark line where a door or lid meets the body
    c=D.curves.new(name,"CURVE"); c.dimensions="3D"; c.bevel_depth=.0019; c.materials.append(line)
    for a,z in edges: q=c.splines.new("POLY"); q.points.add(1); q.points[0].co=(*(T@a),1); q.points[1].co=(*(T@z),1)
    o=D.objects.new(name,c); S.collection.objects.link(o); join(o,g)
count={}
for o in [o for o in D.objects if o.type=="MESH"]:
    G={}
    if o.name.startswith("Cube"): G={"TRUNK" if "Cube.003" in o.name else None:None}
    else:
        for l,a,z,open_ in pieces(o):
            g=group(o.name,len(l),a,z); G.setdefault(g,[]).extend(l)
            if o is b and len(l)>200 and (g in("FR","FL","RR","RL","TRUNK") and z[2]<1.06 and max(abs(a[0]),abs(z[0]))<.9 or len(l)==336): gaps([e for e in open_ if max(e[0].z,e[1].z)<1.0 or g=="TRUNK"],g,"gap_"+(g or "HOOD"))
    for g,l in G.items():
        c=o if len(G)==1 else o.copy()
        if c is not o: c.data=o.data.copy(); S.collection.objects.link(c); m=bmesh.new(); m.from_mesh(c.data); keep=set(l); bmesh.ops.delete(m,geom=[f for f in m.faces if f.index not in keep],context="FACES"); m.to_mesh(c.data); m.free()
        if not o.name.startswith("Cube"): c.name=o.name.split("@")[0]+"@"+(g or "BODY")
        c.data.transform(T); join(c,g); count[g]=count.get(g,0)+len(c.data.polygons)
        if g=="LENS": c.material_slots[0].material=lens
        if g and g.startswith("ARM"): c["arm"]=g[-1] if g[3]=="F" else ""
    if len(G)>1: D.objects.remove(o)
print("GROUPS",count)
def text(s,size,at,wide,space,g=None): # leaning letters, as on the plate of a show car
    c=D.curves.new("plate","FONT"); c.body=s; c.size=size; c.align_x="CENTER"; c.align_y="CENTER"; c.extrude=.001; c.space_character=space; c.shear=.22; c.font=D.fonts.load("C:/Windows/Fonts/arialbd.ttf"); c.materials.append(letter)
    o=D.objects.new("plate",c); S.collection.objects.link(o); o.location=T@Vector(at); o.rotation_euler=(math.pi/2,0,math.pi if g else 0); o.scale=(wide*s_,s_,s_); bpy.context.view_layer.update(); join(o,g)
for y,z,g in((-2.176,.4425,None),(2.125,.745,"TRUNK")): text("COROLLA",.036,(0,y,z+.0245),1.35,1.12,g); text("ALTIS",.080,(0,y,z-.0245),1.5,1.05,g)
white,amber,red=(.86,.93,1),(1,.30,.01),(1,.012,.008); n=lambda x: P+x
S["car"]=json.dumps({"camera":[81.7100830078125,.02772979810833931,.04029866307973862],
    "low":[[n("frontlights_klosz_0@BODY"),white,3],[n("frontlights_main_paint_0"),white,.45]],"tail":[[n("body_Material.005_0@TRUNK"),red,.8],[n("body_Material.005_0@BODY"),red,.8]],
    **{k:[[n("frontlights_Material.014_0@TURN"+k.upper()),amber,4]] for k in "rl"},**{"mirror_"+k:[[n("body_klosz_0@F"+k.upper()),amber,5]] for k in "rl"},**{"back_"+k:[[n("body_Material.003_0@BACK"+k.upper()),amber,4]] for k in "rl"}})
bpy.ops.wm.save_as_mainfile(filepath=out)
