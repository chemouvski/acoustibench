package com.acoustibench.core.acoustics

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GeometryTest {
    @Test
    fun `vec3 basic operations and normalization`() {
        val a = Vec3(3.0, 4.0, 0.0)
        val b = Vec3(1.0, 2.0, 2.0)

        assertEquals(Vec3(4.0, 6.0, 2.0), a + b)
        assertEquals(Vec3(2.0, 2.0, -2.0), a - b)
        assertEquals(Vec3(6.0, 8.0, 0.0), a * 2.0)
        assertEquals(5.0, a.length(), 1e-9)
        assertEquals(11.0, a.dot(b), 1e-9)
        assertEquals(Vec3(0.6, 0.8, 0.0), a.normalized())
        assertEquals(Vec3(0.0, 0.0, 1.0), Vec3(1.0, 0.0, 0.0).cross(Vec3(0.0, 1.0, 0.0)))
    }

    @Test
    fun `vec3 rejects non-finite coordinates and division by zero`() {
        assertThrows(IllegalArgumentException::class.java) { Vec3(Double.NaN, 0.0, 0.0) }
        assertThrows(IllegalArgumentException::class.java) { Vec3(0.0, Double.POSITIVE_INFINITY, 0.0) }
        assertThrows(IllegalArgumentException::class.java) { Vec3(1.0, 2.0, 3.0) / 0.0 }
        assertNull(Vec3.ZERO.normalizedOrNull())
    }

    @Test
    fun `plane reflects point accurately`() {
        val northPlane = Plane(point = Vec3(0.0, 0.0, 0.0), normal = Vec3(0.0, 0.0, 1.0))
        val source = Vec3(1.5, 1.2, 2.0)

        assertEquals(2.0, northPlane.signedDistance(source), 1e-9)
        assertEquals(Vec3(1.5, 1.2, -2.0), northPlane.reflectPoint(source))
    }

    @Test
    fun `ray plane intersection handles hit parallel and behind origin`() {
        val plane = Plane(point = Vec3(0.0, 0.0, 4.0), normal = Vec3(0.0, 0.0, -1.0))

        val hitRay = Ray(origin = Vec3(1.0, 1.0, 1.0), direction = Vec3(0.0, 0.0, 1.0))
        val hitT = Intersections.intersectRayPlane(hitRay, plane)
        assertNotNull(hitT)
        assertEquals(3.0, hitT!!, 1e-9)

        val parallelRay = Ray(origin = Vec3(1.0, 1.0, 1.0), direction = Vec3(1.0, 0.0, 0.0))
        assertNull(Intersections.intersectRayPlane(parallelRay, plane))

        val awayRay = Ray(origin = Vec3(1.0, 1.0, 1.0), direction = Vec3(0.0, 0.0, -1.0))
        assertNull(Intersections.intersectRayPlane(awayRay, plane))
    }

    @Test
    fun `ray and segment aabb intersections handle hit miss and parallel rays`() {
        val box = Aabb(min = Vec3(1.0, 1.0, 1.0), max = Vec3(2.0, 2.0, 2.0))

        val hitRay = Ray(origin = Vec3(0.0, 1.5, 1.5), direction = Vec3(1.0, 0.0, 0.0))
        assertEquals(1.0, Intersections.intersectRayAabb(hitRay, box)!!, 1e-9)

        val missRay = Ray(origin = Vec3(0.0, 3.0, 1.5), direction = Vec3(1.0, 0.0, 0.0))
        assertNull(Intersections.intersectRayAabb(missRay, box))

        // Segment from x=0 to x=4 crosses box at x=1 -> normalized parameter u = 0.25
        val u = Intersections.intersectSegmentAabb(Vec3(0.0, 1.5, 1.5), Vec3(4.0, 1.5, 1.5), box)
        assertNotNull(u)
        assertEquals(0.25, u!!, 1e-9)

        // Segment ending before the box does not hit
        assertNull(Intersections.intersectSegmentAabb(Vec3(0.0, 1.5, 1.5), Vec3(0.5, 1.5, 1.5), box))
    }

    @Test
    fun `aabb overlap versus face touching and clearance`() {
        val a = Aabb(min = Vec3(0.0, 0.0, 0.0), max = Vec3(1.0, 1.0, 1.0))
        val touching = Aabb(min = Vec3(1.0, 0.0, 0.0), max = Vec3(2.0, 1.0, 1.0))
        val overlapping = Aabb(min = Vec3(0.8, 0.2, 0.2), max = Vec3(1.8, 1.2, 1.2))
        val spaced = Aabb(min = Vec3(1.10, 0.0, 0.0), max = Vec3(2.10, 1.0, 1.0))

        assertFalse(a.overlaps(touching))
        assertTrue(a.withinClearance(touching, clearance = 0.02))
        assertTrue(a.overlaps(overlapping))
        assertFalse(a.withinClearance(spaced, clearance = 0.05))
    }
}
