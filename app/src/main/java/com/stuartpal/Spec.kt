package com.stuartpal

/** Geometry of the sprite pieces (generated from your picture; sprite pixels). */
object Spec {
    const val FW = 324.0f
    const val FH = 510.0f
    const val HY = 105.60f            // eye centre y
    const val HRY = 58.80f          // eye radius
    const val IRIS = 41.70f
    const val SHOULDER_Y = 253.5f
    const val ELBOW_Y = 325.5f
    const val L1 = 72.0f            // upper arm length
    const val L2 = 75.3f            // forearm + glove length
    const val HIP_Y = 420.0f
    const val ARM_LAT = 135.6f
    const val LEG_LAT = 40.5f
    const val AXIS = 162.0f
    const val MOUTH_Y = 217.5f
    const val SEAT_DROP = 108f
    const val HAIR_W = 360.0f
    const val HAIR_H = 260.0f
    const val HAIR_Y = 34f                    // hair centre y (top of the head)
    const val COUCH_W = 470.0f
    const val COUCH_H = 250.0f
    const val COUCH_SEAT_Y = 430f             // where the seat cushion top sits (his hips)
    const val COUCH_SEAT_IN = 150f            // seat top inside the couch picture
    const val FRAMES = 6
    val HOLE_CX = floatArrayOf(131.100f, 173.558f, 215.267f, 252.143f, 280.578f, 297.786f)
    val HOLE_RX = floatArrayOf(58.800f, 55.922f, 47.570f, 34.562f, 18.170f, 0.000f)
    val EYE_CX = floatArrayOf(131.100f, 168.181f, 205.040f, 238.067f, 264.029f, 280.386f)
    val MOUTH_CX = floatArrayOf(148.957f, 186.259f, 221.114f, 250.109f, 270.408f, 280.021f)
    val MOUTH_SC = floatArrayOf(1.000f, 0.951f, 0.809f, 0.588f, 0.309f, 0.000f)
}
