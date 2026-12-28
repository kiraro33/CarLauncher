# copies the rendered pictures into the app and writes where each one goes. usage: install.py raw out repo
import glob,json,os,shutil,sys
raw,out,repo=sys.argv[1:4]; info={}
for f in glob.glob(raw+"/info_*.json"): info.update(json.load(open(f)))
res=repo+"/app/src/main/res/drawable-nodpi/"
K=lambda n:f", R.drawable.{n}_k" if os.path.exists(f"{out}/{n}_k.webp") else "" # the same with black paint
FULL={"car_body":"BODY","car_shadow":"SHADOW"}
NAMES={"car_accent":"EDGES","wheel_front":"FRONT_WHEEL","wheel_rear":"REAR_WHEEL","wheel_left":"LEFT_WHEEL","lamp_strip_r":"STRIP_R","lamp_strip_l":"STRIP_L","lamp_low":"LOW","lamp_turn_r":"TURN_R","lamp_turn_l":"TURN_L","lamp_mirror_r":"MIRROR_R"}
t="package app.carlauncher\n\n// Written by design/3d/install.py together with the pictures. Change the scripts there, not this file.\n\n"
for n,k in FULL.items(): t+=f"internal val {k} = Art(R.drawable.{n}, 0, 0, 900, 600{K(n)})\n"
for n,k in NAMES.items(): t+=f"internal val {k} = Art(R.drawable.{n}, {', '.join(map(str,info[n]))}{K(n)})\n"
t+="internal val ALWAYS = listOf("+", ".join([*FULL.values(),*NAMES.values()])+")\n\n"
a=lambda n:f"Art(R.drawable.{n}, {', '.join(map(str,info[n]))}{K(n)})"
t+="/** For the rear right door also as seen past an open front door. */\ninternal val DOOR_ART = mapOf(\n"
for d in ("FL","FR","RL","RR","TRUNK","HOOD"): t+=f"    Door.{d} to listOf({a('door_'+d.lower())}{', '+a('door_rr2') if d=='RR' else ''}),\n"
t+=")\n"
open(repo+"/app/src/main/java/app/carlauncher/CarArt.kt","w",encoding="utf-8",newline="\n").write(t)
for n in [*FULL,*NAMES,"door_rr2",*("door_"+d for d in("fl","fr","rl","rr","trunk","hood"))]:
    for f in (n,n+"_k"):
        if os.path.exists(f"{out}/{f}.webp"): shutil.copyfile(f"{out}/{f}.webp",res+f+".webp")
print(sum(os.path.getsize(f) for f in glob.glob(res+"*.webp"))//1024,"KB"); print(t)
