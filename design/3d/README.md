# The 3D car

The pictures of the car in `app/src/main/res/drawable-nodpi` are rendered in Blender 5.3 from

> "Honda Vezel e:HEV RS (HR-V)" (https://sketchfab.com/3d-models/honda-vezel-ehev-rs-hr-v-bf835b5a5e6f4b79a134db5156992cf0)
> by Asadawut.Kaewma (https://sketchfab.com/Asadawut.Kaewma), licensed under CC-BY-4.0
> (http://creativecommons.org/licenses/by/4.0/). Changed: colours, grille, plate, moving doors, engine bay.

The model itself is not in this repository. Download it as glTF, then run the scripts in this order:

| Script | Does |
| --- | --- |
| `imp.py` | glTF to `car.blend` |
| `prep.py` | groups the parts by door and wheel, colours, grille, plate: `rig.blend` |
| `export.py` | renders the layers: `body`, `accent`, `shadow`, `light`, and the doors `FL FR RL RR RR2 TRUNK HOOD`. Pictures named `_k` show the same with black paint; the app mixes the two into any colour |
| `install.py` | copies the pictures into the app and writes `CarArt.kt` |

`studio.py` holds the camera and the lights. If the camera changes, so do the numbers in `ground()` of `CarScene.kt`.
