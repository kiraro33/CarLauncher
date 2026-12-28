package app.carlauncher

// Written by design/3d/install.py together with the pictures. Change the scripts there, not this file.

internal val BODY = Art(R.drawable.car_body, 0, 0, 900, 600, R.drawable.car_body_k)
internal val SHADOW = Art(R.drawable.car_shadow, 0, 0, 900, 600)
internal val EDGES = Art(R.drawable.car_accent, 92, 122, 888, 567)
internal val FRONT_WHEEL = Art(R.drawable.wheel_front, 336, 387, 518, 591, R.drawable.wheel_front_k)
internal val REAR_WHEEL = Art(R.drawable.wheel_rear, 93, 312, 203, 475, R.drawable.wheel_rear_k)
internal val LEFT_WHEEL = Art(R.drawable.wheel_left, 756, 520, 810, 542, R.drawable.wheel_left_k)
internal val STRIP_R = Art(R.drawable.lamp_strip_r, 443, 288, 687, 422)
internal val STRIP_L = Art(R.drawable.lamp_strip_l, 799, 274, 892, 384)
internal val LOW = Art(R.drawable.lamp_low, 492, 308, 879, 411)
internal val TURN_R = Art(R.drawable.lamp_turn_r, 442, 287, 689, 424)
internal val TURN_L = Art(R.drawable.lamp_turn_l, 797, 273, 892, 385)
internal val MIRROR_R = Art(R.drawable.lamp_mirror_r, 226, 199, 394, 331)
internal val ALWAYS = listOf(BODY, SHADOW, EDGES, FRONT_WHEEL, REAR_WHEEL, LEFT_WHEEL, STRIP_R, STRIP_L, LOW, TURN_R, TURN_L, MIRROR_R)

/** For the rear right door also as seen past an open front door. */
internal val DOOR_ART = mapOf(
    Door.FL to listOf(Art(R.drawable.door_fl, 520, 140, 799, 281, R.drawable.door_fl_k)),
    Door.FR to listOf(Art(R.drawable.door_fr, 55, 146, 478, 560, R.drawable.door_fr_k)),
    Door.RL to listOf(Art(R.drawable.door_rl, 416, 162, 521, 225, R.drawable.door_rl_k)),
    Door.RR to listOf(Art(R.drawable.door_rr, 0, 146, 336, 452, R.drawable.door_rr_k), Art(R.drawable.door_rr2, 0, 146, 273, 349, R.drawable.door_rr2_k)),
    Door.TRUNK to listOf(Art(R.drawable.door_trunk, 90, 10, 390, 232, R.drawable.door_trunk_k)),
    Door.HOOD to listOf(Art(R.drawable.door_hood, 386, 86, 866, 513, R.drawable.door_hood_k)),
)
