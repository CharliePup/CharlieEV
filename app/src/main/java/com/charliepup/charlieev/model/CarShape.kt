package com.charliepup.charlieev.model

/**
 * The points on a car model the effects drawn over it need, in glTF axes (+X driver's side,
 * +Y up, +Z front): the charge port and cable, the bonnet's height along the car, where the
 * windshield starts (the cowl intake) and ends, and the car's size for framing it.
 */
class CarShape(
    val halfLength: Double,
    val halfWidth: Double,
    val height: Double,
    val nose: Double,
    val chargePort: DoubleArray,
    val chargePortNormal: DoubleArray,
    /** Relative to the port. */
    val cable: List<DoubleArray>,
    /** (z along the car, height of the bonnet's top), from the nose back. */
    val hood: List<Pair<Double, Double>>,
    val cowl: Pair<Double, Double>,
    /** Where defrost air ends up the inside of the windshield. */
    val defrostEnd: Pair<Double, Double>,
) {
    fun hoodAt(z: Double): Double {
        if (z >= hood.first().first) return hood.first().second
        for (i in 0 until hood.size - 1) {
            val (z0, y0) = hood[i]
            val (z1, y1) = hood[i + 1]
            if (z <= z0 && z >= z1) return y0 + (y1 - y0) * (z0 - z) / (z0 - z1)
        }
        return hood.last().second
    }

    companion object {
        private fun v(x: Double, y: Double, z: Double) = doubleArrayOf(x, y, z)

        /** tools/model/rig.py's anchors for the IONIQ 5 model. */
        val IONIQ5 = CarShape(
            halfLength = 2.355, halfWidth = 0.98, height = 1.55, nose = 2.35,
            chargePort = v(-0.851, 0.96, -1.67),
            chargePortNormal = v(-0.991, 0.0, -0.133),
            cable = listOf(
                v(-0.188, 0.0, -0.025), v(-0.241, -0.002, -0.027), v(-0.307, -0.06, -0.041), v(-0.357, -0.257, -0.077),
                v(-0.416, -0.5, -0.136), v(-0.496, -0.736, -0.214), v(-0.614, -0.92, -0.333), v(-0.787, -0.958, -0.507),
                v(-1.041, -0.944, -0.75), v(-1.488, -0.945, -1.151), v(-1.883, -0.944, -1.5),
            ),
            hood = listOf(
                2.25 to 0.757, 2.2 to 0.794, 2.1 to 0.85, 2.0 to 0.894, 1.9 to 0.928, 1.8 to 0.953,
                1.7 to 0.973, 1.6 to 0.99, 1.5 to 1.003, 1.4 to 1.013,
            ),
            cowl = 1.31 to 0.975,
            defrostEnd = 0.45 to 1.39,
        )
    }
}
