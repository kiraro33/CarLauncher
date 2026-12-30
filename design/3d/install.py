# copies the rendered pictures into the app and writes where each one goes. usage: install.py raw out repo
import glob,json,os,shutil,sys
raw,out,repo=sys.argv[1:4]; info={}; whole=sys.argv[4:] # with a name after them: a car of its own, all of it into the folder of that name
for f in glob.glob(raw+"/info_*.json"): info.update(json.load(open(f)))
if whole:
    info.setdefault("car_body",[0,0,900,600]); info.setdefault("car_shadow",[0,0,900,600]); info.pop("ground",None)
    info.update({n+"_k":info[n] for n in list(info) if n+"_k" not in info and os.path.exists(f"{out}/{n}_k.webp")}); to=f"{repo}/app/src/main/assets/{whole[0]}/"; shutil.rmtree(to,ignore_errors=True); os.makedirs(to)
    own=sorted(n for n in info if not n.startswith("spin/00_")) # the usual view has pictures of its own
    for n in own: shutil.copyfile(f"{out}/{n}.webp",to+n.removeprefix("spin/")+".webp")
    open(to+"index.txt","w",newline="\n").write("".join(f"{n.removeprefix('spin/')} {' '.join(map(str,info[n]))}\n" for n in own)); sys.exit(print(whole[0],len(own),"pictures",sum(os.path.getsize(to+f) for f in os.listdir(to))//1024,"KB"))
spin=sorted(n for n in info if n.startswith("spin/")) # the car from all sides, with a list of where each picture goes
if spin:
    to=repo+"/app/src/main/assets/spin/"; os.makedirs(to,exist_ok=True)
    for n in spin: shutil.copyfile(f"{out}/{n}.webp",to+n[5:]+".webp")
    open(to+"index.txt","w",newline="\n").write("".join(f"{n[5:]} {' '.join(map(str,info[n]))}\n" for n in spin)); print(len(spin),"pictures",sum(os.path.getsize(to+n[5:]+".webp") for n in spin)//1024,"KB")
for v in ("rs22","el22"): # what the other models have of their own
    info.update({n+"_k":info[n] for n in list(info) if n.startswith(v+"/") and n+"_k" not in info and os.path.exists(f"{out}/{n}_k.webp")}) # doors and wheels with black paint
    own=sorted(n for n in info if n.startswith(v+"/")); to=f"{repo}/app/src/main/assets/{v}/"
    if not own: continue
    shutil.rmtree(to,ignore_errors=True); os.makedirs(to)
    for n in own: shutil.copyfile(f"{out}/{n}.webp",to+n[5:]+".webp")
    open(to+"index.txt","w",newline="\n").write("".join(f"{n[5:]} {' '.join(map(str,info[n]))}\n" for n in own)); print(v,len(own),"pictures",sum(os.path.getsize(to+n[5:]+".webp") for n in own)//1024,"KB")
if "car_accent" not in info: sys.exit()
res=repo+"/app/src/main/res/drawable-nodpi/"
K=lambda n:f", R.drawable.{n}_k" if os.path.exists(f"{out}/{n}_k.webp") else "" # the same with black paint
FULL={"car_body":"BODY","car_shadow":"SHADOW"}
NAMES={"car_accent":"EDGES","wheel_front":"FRONT_WHEEL","wheel_rear":"REAR_WHEEL","wheel_left":"LEFT_WHEEL","lamp_strip_r":"STRIP_R","lamp_strip_l":"STRIP_L","lamp_low":"LOW","lamp_turn_r":"TURN_R","lamp_turn_l":"TURN_L","lamp_mirror_r":"MIRROR_R"}
t="package app.carlauncher\n\n// Written by design/3d/install.py together with the pictures. Change the scripts there, not this file.\n\n"
for n,k in FULL.items(): t+=f"internal val {k} = Art(\"{n}\", R.drawable.{n}, 0, 0, 900, 600{K(n)})\n"
for n,k in NAMES.items(): t+=f"internal val {k} = Art(\"{n}\", R.drawable.{n}, {', '.join(map(str,info[n]))}{K(n)})\n"
t+='internal val MIRROR_L = Art("lamp_mirror_l", 0, 0, 0, 0, 0) // hidden on the HR-Vs; a car of its own may show it\n'
t+="internal val ALWAYS = listOf("+", ".join([*FULL.values(),*NAMES.values(),"MIRROR_L"])+")\n\n"
a=lambda n:f"Art(\"{n}\", R.drawable.{n}, {', '.join(map(str,info[n]))}{K(n)})"
t+="/** For the rear right door also as seen past an open front door. */\ninternal val DOOR_ART = mapOf(\n"
for d in ("FL","FR","RL","RR","TRUNK","HOOD"): t+=f"    Door.{d} to listOf({a('door_'+d.lower())}{', '+a('door_rr2') if d=='RR' else ''}),\n"
t+=")\n"
open(repo+"/app/src/main/java/app/carlauncher/CarArt.kt","w",encoding="utf-8",newline="\n").write(t)
for n in [*FULL,*NAMES,"door_rr2",*("door_"+d for d in("fl","fr","rl","rr","trunk","hood"))]:
    for f in (n,n+"_k"):
        if os.path.exists(f"{out}/{f}.webp"): shutil.copyfile(f"{out}/{f}.webp",res+f+".webp")
print(sum(os.path.getsize(f) for f in glob.glob(res+"*.webp"))//1024,"KB"); print(t)
