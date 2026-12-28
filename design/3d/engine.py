# What is under the bonnet of an HR-V e:HEV, in simple shapes. Metres; -y is the front of the car, -x its right.
import bpy,math
from mathutils import Vector
D=bpy.data
def mat(n,col,met=0,rough=.5):
    m=D.materials.new("eng_"+n); m.use_nodes=True; p=m.node_tree.nodes["Principled BSDF"]; p.inputs["Base Color"].default_value=(*col,1); p.inputs["Metallic"].default_value=met; p.inputs["Roughness"].default_value=rough; return m
def build():
    black=mat("black",(.028,.029,.032),0,.42); deep=mat("deep",(.006,.006,.007),0,.8); alu=mat("alu",(.50,.51,.53),.9,.38); grey=mat("grey",(.10,.105,.11),.3,.45)
    orange=mat("orange",(.95,.13,.004),0,.4); milk=mat("milk",(.72,.72,.66),0,.4); blue=mat("blue",(.01,.09,.62),0,.35); red=mat("red",(.62,.012,.012),0,.4); yellow=mat("yellow",(.85,.6,.02)); letter=mat("letter",(.30,.31,.33),.3,.4)
    made=[]
    def put(o,m,bevel=0,n="eng"):
        o.name=n; o.data.materials.clear(); o.data.materials.append(m)
        if bevel: b=o.modifiers.new("b","BEVEL"); b.width=bevel; b.segments=3
        made.append(o); return o
    def box(x0,x1,y0,y1,z0,z1,m,bevel=.008,tilt=0):
        bpy.ops.mesh.primitive_cube_add(size=1,location=((x0+x1)/2,(y0+y1)/2,(z0+z1)/2)); o=bpy.context.object; o.scale=(x1-x0,y1-y0,z1-z0); bpy.ops.object.transform_apply(location=False,rotation=False,scale=True); o.rotation_euler[0]=math.radians(tilt); return put(o,m,bevel)
    def can(x,y,z0,z1,r,m,bevel=.004):
        bpy.ops.mesh.primitive_cylinder_add(radius=r,depth=z1-z0,location=(x,y,(z0+z1)/2),vertices=32); return put(bpy.context.object,m,bevel)
    def pipe(pts,r,m,ribs=False):
        c=D.curves.new("pipe","CURVE"); c.dimensions="3D"; c.bevel_depth=r; c.bevel_resolution=5; s=c.splines.new("NURBS"); s.points.add(len(pts)-1)
        for p,q in zip(s.points,pts): p.co=(*q,1)
        s.use_endpoint_u=True; s.order_u=3; o=D.objects.new("eng",c); bpy.context.scene.collection.objects.link(o); c.materials.append(m); made.append(o)
        if ribs:
            for a,b in zip(pts,pts[1:]):
                a,b=Vector(a),Vector(b); k=max(1,int((b-a).length/.016))
                for i in range(k):
                    bpy.ops.mesh.primitive_torus_add(major_radius=r,minor_radius=.0045,location=a.lerp(b,(i+.5)/k),rotation=(b-a).to_track_quat("Z","Y").to_euler(),major_segments=24,minor_segments=6); put(bpy.context.object,m)
    def text(t,size,x,y,z,tilt,m):
        c=D.curves.new("t","FONT"); c.body=t; c.size=size; c.extrude=.0012; c.offset=.0006; c.align_x=c.align_y="CENTER"; c.space_character=1.25; o=D.objects.new("eng",c); bpy.context.scene.collection.objects.link(o); o.location=(x,y,z); o.rotation_euler=(math.radians(tilt),0,0); c.materials.append(m); made.append(o)
    # the bay itself
    box(-.70,.70,-1.78,-1.02,.36,.40,deep,0)
    for s in (-1,1): box(min(s*.60,s*.72),max(s*.60,s*.72),-1.60,-1.02,.40,.70,black,.02)
    # cover over the radiator: narrow at the front between the lamps
    me=D.meshes.new("cover"); top=[(-.60,-1.63,.672),(.60,-1.63,.672),(.52,-1.80,.655),(.36,-1.98,.630),(-.36,-1.98,.630),(-.52,-1.80,.655)]
    me.from_pydata(top+[(x,y,z-.05) for x,y,z in top],[],[(0,5,4,3,2,1),(6,7,8,9,10,11)]+[(i,(i+1)%6,(i+1)%6+6,i+6) for i in range(6)]); o=D.objects.new("eng",me); bpy.context.scene.collection.objects.link(o); put(o,black,.012)
    can(-.20,-1.84,.60,.664,.058,black); can(-.20,-1.84,.61,.667,.050,deep)
    box(-.075,.075,-1.89,-1.77,.62,.666,deep,.01); box(-.05,.05,-1.85,-1.82,.65,.682,grey,.005); can(0,-1.80,.66,.685,.012,alu)
    for x,y in ((-.14,-1.70),(.14,-1.70),(-.45,-1.72),(.45,-1.72),(-.30,-1.92),(.30,-1.92),(.33,-1.76)): can(x,y,.65,.684 if abs(x)<.2 else .676,.013,grey if abs(x)<.2 else milk if x==.33 else deep)
    # air filter box, its duct to the front, hose and resonator
    box(-.255,-.035,-1.59,-1.31,.50,.635,black,.012); box(-.262,-.028,-1.60,-1.30,.640,.712,black,.016,1.5)
    for k in range(4): box(-.235+k*.055,-.205+k*.055,-1.605,-1.597,.52,.63,grey,.002)
    text("HONDA",.036,-.145,-1.55,.7185,1.5,letter)
    for y in (-1.40,-1.44): box(-.24,-.05,y-.006,y+.006,.708,.717,black,.003)
    pipe([(-.262,-1.44,.63),(-.32,-1.47,.65),(-.355,-1.56,.66)],.040,black,True); pipe([(-.355,-1.56,.66),(-.365,-1.68,.665),(-.345,-1.80,.655)],.052,black)
    pipe([(-.03,-1.42,.68),(.03,-1.42,.69),(.07,-1.42,.69)],.036,black,True); box(.06,.17,-1.55,-1.33,.55,.715,black,.02); box(.04,.13,-1.56,-1.47,.50,.66,black,.015)
    # engine behind, with its loom
    box(-.30,.12,-1.27,-1.08,.48,.70,grey,.02); box(-.26,.02,-1.24,-1.15,.69,.735,black,.01); box(-.12,-.05,-1.30,-1.24,.70,.745,grey,.006); can(-.09,-1.27,.74,.755,.018,black)
    for x in (-.22,-.12,-.02,.08): pipe([(x,-1.12,.74),(x+.03,-1.18,.765),(x+.02,-1.27,.72)],.009,black)
    pipe([(.02,-1.10,.74),(.10,-1.14,.775),(.14,-1.25,.74),(.13,-1.34,.70)],.014,black); pipe([(-.02,-1.2,.76),(.06,-1.21,.77),(.09,-1.29,.73)],.008,alu)
    # power unit of the hybrid, and the orange high voltage cables
    box(.16,.34,-1.50,-1.13,.50,.725,alu,.022); box(.18,.32,-1.31,-1.16,.72,.745,alu,.012); box(.225,.295,-1.225,-1.19,.744,.748,yellow,.001); box(.225,.32,-1.46,-1.36,.72,.765,black,.01)
    for k in range(5): box(.165,.335,-1.505,-1.499,.54+k*.03,.55+k*.03,grey,.001)
    pipe([(.23,-1.12,.755),(.27,-1.09,.79),(.335,-1.13,.79),(.36,-1.24,.77),(.365,-1.34,.74)],.022,orange,True); pipe([(.365,-1.34,.74),(.37,-1.42,.70),(.365,-1.50,.62)],.024,black,True)
    pipe([(-.33,-1.10,.77),(-.39,-1.14,.785),(-.42,-1.26,.77),(-.425,-1.42,.74),(-.405,-1.58,.68),(-.40,-1.64,.62)],.018,orange,True); box(-.37,-.31,-1.13,-1.09,.745,.79,orange,.008)
    bpy.ops.mesh.primitive_torus_add(major_radius=.017,minor_radius=.0055,location=(-.33,-1.34,.735),rotation=(1.2,0,.3)); put(bpy.context.object,orange)
    # left in the picture: air conditioning pipes, pump, washer filler
    box(-.60,-.47,-1.33,-1.12,.50,.68,alu,.02); can(-.53,-1.18,.66,.72,.040,alu); can(-.56,-1.29,.64,.705,.028,grey); box(-.47,-.38,-1.40,-1.20,.48,.66,grey,.02)
    pipe([(-.42,-1.08,.78),(-.48,-1.12,.79),(-.535,-1.27,.76),(-.52,-1.38,.73)],.011,alu); pipe([(-.38,-1.08,.78),(-.45,-1.16,.795),(-.50,-1.30,.765),(-.495,-1.38,.735)],.009,alu)
    pipe([(-.52,-1.38,.73),(-.49,-1.50,.70),(-.445,-1.62,.64)],.018,black); pipe([(-.61,-1.06,.77),(-.63,-1.2,.765),(-.60,-1.36,.74),(-.56,-1.50,.70)],.014,black,True)
    can(-.545,-1.625,.56,.685,.036,milk); can(-.545,-1.625,.685,.712,.040,blue,.006); box(-.52,-.47,-1.66,-1.59,.56,.66,milk,.015)
    # brake fluid, coolant, battery, fuses
    box(-.305,-.205,-1.10,-1.03,.70,.79,milk,.02); can(-.255,-1.065,.79,.815,.030,black,.006)
    box(.375,.455,-1.62,-1.52,.52,.675,milk,.016); can(.415,-1.57,.675,.70,.026,black); can(.415,-1.57,.70,.712,.021,red)
    box(.475,.60,-1.70,-1.44,.46,.655,blue,.008); box(.480,.595,-1.70,-1.45,.655,.675,black,.004); box(.505,.615,-1.55,-1.41,.668,.722,red,.01); can(.505,-1.66,.675,.69,.014,alu); pipe([(.505,-1.66,.69),(.48,-1.63,.71),(.455,-1.52,.70),(.45,-1.40,.66)],.010,black)
    box(.44,.63,-1.36,-1.08,.52,.745,black,.014); box(.432,.638,-1.37,-1.07,.745,.775,black,.012); box(.47,.60,-1.35,-1.10,.773,.783,black,.004)
    pipe([(.40,-1.08,.77),(.42,-1.2,.775),(.43,-1.36,.73),(.52,-1.42,.72)],.010,black)
    print("GRILLE engine parts",len(made),"highest",round(max((o.matrix_world@Vector(c)).z for o in made for c in o.bound_box),3))
