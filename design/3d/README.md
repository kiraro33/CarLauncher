# The 3D car

The pictures of the car in `app/src/main/res/drawable-nodpi` and `app/src/main/assets` are rendered in Blender 5.3 from

> "Honda Vezel e:HEV RS (HR-V)" (https://sketchfab.com/3d-models/honda-vezel-ehev-rs-hr-v-bf835b5a5e6f4b79a134db5156992cf0)
> by Asadawut.Kaewma (https://sketchfab.com/Asadawut.Kaewma), licensed under CC-BY-4.0
> (http://creativecommons.org/licenses/by/4.0/). Changed: colours, plate, moving doors, engine bay.
>
> "2022 Honda HR-V e:Hev" (https://sketchfab.com/3d-models/2022-honda-hr-v-ehev-e9128a46adc34e5e995ab7e8ad36339c)
> by tonielpro520 (https://sketchfab.com/tonielpro520), licensed under CC-BY-4.0. Used: front bumper, grille, tail lamps and
> the name at the back. Changed: colours, and a grille of the RS 2022 made after photos.

The models themselves are not in this repository. Download them as glTF, then run the scripts in this order:

| Script | Does |
| --- | --- |
| `imp.py` | glTF to `car.blend` |
| `prep.py` | groups the parts by door and wheel, colours, plate: `rig.blend` |
| `imp.py`, `place22.py` | the same for the model of 2022: `el.blend`, its parts placed on the first car |
| `models.py` | puts both into `all.blend`: one car, and the parts that only the RS 2025, RS 2022 or EL 2022 has |
| `export.py` | renders the layers: `body`, `accent`, `shadow`, `light`, and the doors `FL FR RL RR RR2 TRUNK HOOD`. Pictures named `_k` show the same with black paint; the app mixes the two into any colour |
| `export.py` for the others | `models0-72` renders what the other two look like where they differ, as patches for the pictures of the first; `MODEL=rs22` with a part from above renders that part anew for one model |
| `install.py` | copies the pictures into the app and writes `CarArt.kt` |

`studio.py` holds the camera and the lights. If the camera changes, so do the numbers in `ground()` of `CarScene.kt`.
