package com.acoustibench.core.acoustics

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Cartesian coordinate axis for a right-handed room space in meters:
 * - [X]: West (`0`) to East (`width`)
 * - [Y]: Floor (`0`) to Ceiling (`height`)
 * - [Z]: North (`0`) to South (`length`)
 */
enum class Axis {
    X,
    Y,
    Z,
}

/**
 * Immutable 3D vector in meters. All components must be finite IEEE-754 doubles.
 */
data class Vec3(
    val x: Double,
    val y: Double,
    val z: Double,
) {
    init {
        require(x.isFinite() && y.isFinite() && z.isFinite()) {
            "Vec3 components must be finite, got ($x, $y, $z)"
        }
    }

    operator fun plus(other: Vec3): Vec3 = Vec3(x + other.x, y + other.y, z + other.z)

    operator fun minus(other: Vec3): Vec3 = Vec3(x - other.x, y - other.y, z - other.z)

    operator fun times(scalar: Double): Vec3 {
        require(scalar.isFinite()) { "Scalar must be finite, got $scalar" }
        return Vec3(x * scalar, y * scalar, z * scalar)
    }

    operator fun div(scalar: Double): Vec3 {
        require(scalar.isFinite() && abs(scalar) > EPSILON) {
            "Divisor must be finite and non-zero, got $scalar"
        }
        return Vec3(x / scalar, y / scalar, z / scalar)
    }

    operator fun unaryMinus(): Vec3 = Vec3(-x, -y, -z)

    fun dot(other: Vec3): Double = x * other.x + y * other.y + z * other.z

    fun cross(other: Vec3): Vec3 =
        Vec3(
            x = y * other.z - z * other.y,
            y = z * other.x - x * other.z,
            z = x * other.y - y * other.x,
        )

    fun lengthSquared(): Double = x * x + y * y + z * z

    fun length(): Double = sqrt(lengthSquared())

    fun distanceTo(other: Vec3): Double = (this - other).length()

    fun normalized(): Vec3 {
        val len = length()
        require(len > EPSILON) { "Cannot normalize zero-length vector $this" }
        return this / len
    }

    fun normalizedOrNull(): Vec3? {
        val len = length()
        return if (len > EPSILON) this / len else null
    }

    fun component(axis: Axis): Double =
        when (axis) {
            Axis.X -> x
            Axis.Y -> y
            Axis.Z -> z
        }

    companion object {
        val ZERO = Vec3(0.0, 0.0, 0.0)
        const val EPSILON = 1e-9
    }
}

/**
 * Geometric ray `origin + t * unitDirection` for `t >= 0`.
 */
data class Ray(
    val origin: Vec3,
    val direction: Vec3,
) {
    init {
        require(direction.length() > Vec3.EPSILON) {
            "Ray direction must be non-zero, got $direction"
        }
    }

    val unitDirection: Vec3 = direction.normalized()

    fun pointAt(t: Double): Vec3 {
        require(t.isFinite()) { "Ray parameter t must be finite, got $t" }
        return origin + unitDirection * t
    }
}

/**
 * Infinite plane defined by a [point] on the plane and a non-zero [normal] vector.
 */
data class Plane(
    val point: Vec3,
    val normal: Vec3,
) {
    init {
        require(normal.length() > Vec3.EPSILON) {
            "Plane normal must be non-zero, got $normal"
        }
    }

    val unitNormal: Vec3 = normal.normalized()

    fun signedDistance(p: Vec3): Double = (p - point).dot(unitNormal)

    /**
     * Reflects [p] across this plane (used for the image-source reflection method).
     */
    fun reflectPoint(p: Vec3): Vec3 = p - unitNormal * (2.0 * signedDistance(p))
}

/**
 * Axis-aligned bounding box in meters.
 */
data class Aabb(
    val min: Vec3,
    val max: Vec3,
) {
    init {
        require(min.x <= max.x && min.y <= max.y && min.z <= max.z) {
            "Invalid AABB: min=$min must be <= max=$max on all axes"
        }
    }

    fun contains(p: Vec3, tolerance: Double = 1e-6): Boolean {
        require(tolerance >= 0.0 && tolerance.isFinite()) {
            "Tolerance must be finite and >= 0, got $tolerance"
        }
        return p.x >= min.x - tolerance &&
            p.x <= max.x + tolerance &&
            p.y >= min.y - tolerance &&
            p.y <= max.y + tolerance &&
            p.z >= min.z - tolerance &&
            p.z <= max.z + tolerance
    }

    fun containsAabb(other: Aabb, tolerance: Double = 1e-6): Boolean {
        require(tolerance >= 0.0 && tolerance.isFinite()) {
            "Tolerance must be finite and >= 0, got $tolerance"
        }
        return other.min.x >= min.x - tolerance &&
            other.max.x <= max.x + tolerance &&
            other.min.y >= min.y - tolerance &&
            other.max.y <= max.y + tolerance &&
            other.min.z >= min.z - tolerance &&
            other.max.z <= max.z + tolerance
    }

    /**
     * Returns true when both boxes strictly penetrate on all three axes by more than [epsilon].
     * Face-touching boxes return false.
     */
    fun overlaps(other: Aabb, epsilon: Double = 1e-6): Boolean {
        require(epsilon >= 0.0 && epsilon.isFinite()) {
            "Epsilon must be finite and >= 0, got $epsilon"
        }
        return min.x < other.max.x - epsilon &&
            max.x > other.min.x + epsilon &&
            min.y < other.max.y - epsilon &&
            max.y > other.min.y + epsilon &&
            min.z < other.max.z - epsilon &&
            max.z > other.min.z + epsilon
    }

    /**
     * Returns true when this box violates a minimum [clearance] around [other]
     * (i.e. expanded AABBs overlap on all three axes).
     */
    fun withinClearance(other: Aabb, clearance: Double): Boolean {
        require(clearance >= 0.0 && clearance.isFinite()) {
            "Clearance must be finite and >= 0, got $clearance"
        }
        return min.x < other.max.x + clearance &&
            max.x + clearance > other.min.x &&
            min.y < other.max.y + clearance &&
            max.y + clearance > other.min.y &&
            min.z < other.max.z + clearance &&
            max.z + clearance > other.min.z
    }

    fun distanceToPoint(p: Vec3): Double {
        val dx = when {
            p.x < min.x -> min.x - p.x
            p.x > max.x -> p.x - max.x
            else -> 0.0
        }
        val dy = when {
            p.y < min.y -> min.y - p.y
            p.y > max.y -> p.y - max.y
            else -> 0.0
        }
        val dz = when {
            p.z < min.z -> min.z - p.z
            p.z > max.z -> p.z - max.z
            else -> 0.0
        }
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    fun center(): Vec3 = Vec3((min.x + max.x) * 0.5, (min.y + max.y) * 0.5, (min.z + max.z) * 0.5)

    fun size(): Vec3 = max - min

    fun volume(): Double {
        val s = size()
        return s.x * s.y * s.z
    }
}

/**
 * Deterministic ray/plane, ray/AABB, and segment/AABB intersection routines.
 */
object Intersections {
    /**
     * Returns the ray parameter `t >= minT` where [ray] intersects [plane],
     * or `null` if the ray is parallel to the plane or hits behind [minT].
     */
    fun intersectRayPlane(
        ray: Ray,
        plane: Plane,
        minT: Double = 1e-6,
    ): Double? {
        require(minT.isFinite() && minT >= 0.0) { "minT must be finite and >= 0, got $minT" }
        val denom = ray.unitDirection.dot(plane.unitNormal)
        if (abs(denom) < Vec3.EPSILON) {
            return null
        }
        val t = (plane.point - ray.origin).dot(plane.unitNormal) / denom
        return if (t >= minT) t else null
    }

    /**
     * Kay-Kajiya slab ray-AABB intersection. Returns the earliest `t` in `[minT, maxT]`,
     * or `null` if no intersection exists in that interval.
     */
    fun intersectRayAabb(
        ray: Ray,
        aabb: Aabb,
        minT: Double = 1e-6,
        maxT: Double = Double.POSITIVE_INFINITY,
    ): Double? {
        require(minT.isFinite() && minT >= 0.0) { "minT must be finite and >= 0, got $minT" }
        require(maxT >= minT) { "maxT ($maxT) must be >= minT ($minT)" }

        var tNear = minT
        var tFar = maxT

        val origins = doubleArrayOf(ray.origin.x, ray.origin.y, ray.origin.z)
        val dirs = doubleArrayOf(ray.unitDirection.x, ray.unitDirection.y, ray.unitDirection.z)
        val mins = doubleArrayOf(aabb.min.x, aabb.min.y, aabb.min.z)
        val maxs = doubleArrayOf(aabb.max.x, aabb.max.y, aabb.max.z)

        for (i in 0 until 3) {
            val dir = dirs[i]
            val o = origins[i]
            val bMin = mins[i]
            val bMax = maxs[i]

            if (abs(dir) < Vec3.EPSILON) {
                if (o < bMin || o > bMax) {
                    return null
                }
            } else {
                val invDir = 1.0 / dir
                var t1 = (bMin - o) * invDir
                var t2 = (bMax - o) * invDir
                if (t1 > t2) {
                    val tmp = t1
                    t1 = t2
                    t2 = tmp
                }
                tNear = max(tNear, t1)
                tFar = min(tFar, t2)
                if (tNear > tFar) {
                    return null
                }
            }
        }
        return tNear
    }

    /**
     * Checks whether the finite line segment `[start, end]` intersects [aabb] strictly within
     * normalized parameter `[endpointMargin, 1.0 - endpointMargin]`.
     *
     * Returns the normalized hit parameter `u in [endpointMargin, 1.0 - endpointMargin]`, or `null`.
     */
    fun intersectSegmentAabb(
        start: Vec3,
        end: Vec3,
        aabb: Aabb,
        endpointMargin: Double = 1e-6,
    ): Double? {
        require(endpointMargin in 0.0..0.49) {
            "endpointMargin must be in [0.0, 0.49], got $endpointMargin"
        }
        val delta = end - start
        val length = delta.length()
        if (length <= Vec3.EPSILON) {
            return null
        }
        val minT = length * endpointMargin
        val maxT = length * (1.0 - endpointMargin)
        if (maxT <= minT) {
            return null
        }
        val hitT = intersectRayAabb(Ray(start, delta), aabb, minT = minT, maxT = maxT) ?: return null
        return hitT / length
    }
}
