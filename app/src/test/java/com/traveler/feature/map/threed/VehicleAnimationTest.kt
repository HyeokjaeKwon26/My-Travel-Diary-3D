package com.traveler.feature.map.threed

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.TravelStoryTimeline
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class VehicleAnimationTest {
    private fun scene(points:List<GeoPoint>,mode:TransportMode):SceneGeometry {
        val base=CanyonDemo.trip().days.flatMap { it.items }.filterIsInstance<TripDayItem.MovementItem>().first().segment
        val movement=base.copy(startPoint=points.first(),endPoint=points.last(),simplifiedPoints=points,
            transport=TransportPrediction(mode,1f,"Fixture"))
        val model=TravelMapRenderModel(emptyList(),listOf(movement))
        return SceneGeometry(model,TravelStoryTimeline.build(model),emptyList())
    }

    @Test fun sparseContinentalAndDatelineFlightsStayAboveEarthAndFaceTheirPath() {
        for(points in listOf(listOf(GeoPoint(42.36,-71.06),GeoPoint(36.17,-115.14)),
            listOf(GeoPoint(40.0,170.0,9500.0),GeoPoint(40.0,-160.0,9500.0)))) {
            val scene=scene(points,TransportMode.AIRPLANE)
            assertTrue(scene.routes.single().xyz.size>30)
            var checked=0
            for(i in 5..95) {
                val state=scene.timeline.evaluate(i/100f)
                if(state.currentSegment==null) continue
                val motion=scene.motion(state.copy(currentHeadingDegrees=0f))
                assertTrue("Flight entered globe",motion.position.length()>1.0)
                assertEquals(0.0,motion.forward.dot(motion.position.unit()),1e-8)
                val future=scene.motion(state.copy(storyTimeMs=state.storyTimeMs+1000)).position
                if((future-motion.position).length()>1e-10)
                    assertTrue("Nose points away from motion",motion.forward.dot(future-motion.position)>0)
                scene.motion(scene.timeline.evaluate(.9f))
                assertEquals("Seeking must not retain a previous heading",motion,scene.motion(state.copy(currentHeadingDegrees=0f)))
                checked++
            }
            assertTrue(checked>30)
        }
    }

    @Test fun uphillAndDownhillPitchFollowRealElevationWithoutAmplification() {
        for(sign in listOf(-1,1)) {
            val scene=scene(listOf(GeoPoint(36.0,-112.0,1800.0),GeoPoint(36.03,-112.0,1800.0+sign*500)),TransportMode.CAR)
            val state = scene.timeline.evaluate(.5f)
            val slope = scene.motion(state).slope
            assertTrue(sign * slope > .02)
            val pose=VehicleAnimation.pose(TransportMode.CAR,0.0,slope,0.0)
            assertTrue(sign * pose.pitch > 0)
            assertTrue(abs(pose.pitch) <= minOf(abs(slope), Math.toRadians(6.0)))
        }
    }

    @Test fun flatRoadKeepsARigidBodyWhileWheelsTurn() {
        for (mode in listOf(TransportMode.CAR, TransportMode.BUS)) {
            for (frame in 0..240) {
                val pose = VehicleAnimation.pose(mode, frame / 30.0, 0.0, 0.0)
                assertEquals(VehiclePose(0.0, 0.0, 0.0, 1.0, pose.phase), pose)
                assertTrue(abs(VehicleAnimation.pose(mode, frame / 30.0, 1.0, -1.0).roll) <= Math.toRadians(2.0))
            }
        }
    }

    @Test fun roughRoadIsBoundedWithoutChangingRouteOrDependingOnFrameOrder() {
        val points = (0..80).map { i ->
            GeoPoint(36.0 + i * .001, -112.0, 500.0 + 100 * sin(i * .6))
        }
        val scene = scene(points, TransportMode.CAR)
        val line = scene.timeline
        var previous = 0.0
        var changes = 0
        for (n in 0 until (line.totalStoryDurationSeconds * 30).toInt()) {
            val state = line.evaluateAtStoryTime(n / 30f)
            val motion = scene.motion(state)
            assertEquals(scene.routePosition(state), motion.position)
            val pose = VehicleAnimation.pose(TransportMode.CAR, n / 30.0, motion.slope, motion.turn)
            assertTrue(abs(pose.pitch - previous) <= Math.toRadians(.301))
            if (abs(pose.pitch) > .0001) changes++
            previous = pose.pitch
            scene.motion(line.evaluate(.97f))
            assertEquals(motion, scene.motion(state))
        }
        assertTrue(changes > 10)
    }

    @Test fun tyresStayPlantedAndOnlyHubsSpin() {
        val road = ToyVehicle.RoadMesh()
        for (mode in listOf(TransportMode.CAR, TransportMode.BUS, TransportMode.CAR)) {
            val start = road.sample(mode, 0.0).copyOf()
            val spun = road.sample(mode, .37)
            assertFalse(start.contentEquals(spun))
            for (i in start.indices step 7) {
                assertEquals(start[i], spun[i], 0f)
                if (start[i+1] < .1f) assertEquals(start[i+1], spun[i+1], 0f)
            }
            assertEquals(0f, (1 until spun.size step 7).minOf { spun[it] }, 1e-6f)
            assertArrayEquals(start, road.sample(mode, 0.0), 0f)
        }
        val roadScene = scene(listOf(GeoPoint(0.0,0.0), GeoPoint(0.0,.02)), TransportMode.CAR)
        val mid = roadScene.timeline.evaluate(.5f)
        val pose = roadScene.motion(mid)
        assertTrue(checkNotNull(pose.wheelPhase) > 0.0)
        assertEquals(pose, roadScene.motion(mid.copy(animationTimeSeconds = 420.0)))
    }

    @Test fun northWrappingBendsAndCameraFloorAreContinuous() {
        val trip = scene((0..14).map {
            GeoPoint(36.0 + it * .002, -112.0 + (if (it % 2 == 0) .0004 else -.0004))
        }, TransportMode.CAR)
        val states = (1..99).map { trip.timeline.evaluate(it / 100f) }
        val poses = states.map(trip::motion)
        for ((i, pose) in poses.withIndex()) {
            assertTrue(pose.cameraForward.dot(EarthGeometry.north(states[i].currentPosition)) > .8)
            assertEquals(1.0, pose.forward.length(), 1e-8)
            assertTrue(abs(VehicleAnimation.pose(TransportMode.CAR, 0.0, pose.slope, pose.turn).roll) <= Math.toRadians(2.0))
        }
        assertEquals(poses, states.reversed().map(trip::motion).reversed())
        for (i in 0..400) {
            val h = 1000.0 + i
            val y = cameraClearance(h, 1000.0)
            assertTrue(y >= max(1200.0, h))
            val step = cameraClearance(h+1, 1000.0) - y
            assertTrue(step in 0.0..1.0)
        }
    }

    @Test fun canyonStressKeepsPositionAndRateAcrossEveryPlaybackSpeed() {
        val pack = java.io.File("src/main/assets/terrain/grand_canyon.terrain.json").inputStream().use {
            com.traveler.core.terrain.TerrainPack.read(it)
        }
        val base = CanyonDemo.trip().days.flatMap { it.items }.filterIsInstance<TripDayItem.MovementItem>().first().segment
        val model = TravelMapRenderModel(emptyList(), listOf(base))
        val line = TravelStoryTimeline.build(model)
        val canyon = SceneGeometry(model, line, listOf(pack))
        val flat = SceneGeometry(model, line, emptyList())
        for (speed in listOf(.5, 1.0, 1.5, 2.0, 3.0, 4.0, 8.0)) {
            var last = 0.0
            for (i in 0..(line.totalStoryDurationSeconds * 30 / speed).toInt()) {
                val at = i * speed / 30.0
                val state = line.evaluateAtStoryTime(at.toFloat())
                if (state.currentSegment == null) continue
                val sample = canyon.motion(state)
                val pose = VehicleAnimation.pose(TransportMode.CAR, at, sample.slope, sample.turn)
                assertTrue(abs(pose.pitch - last) <= Math.toRadians(.301 * speed))
                assertEquals(canyon.routePosition(state), sample.position)
                assertEquals(0.0, flat.motion(state).slope, 1e-9)
                last = pose.pitch
            }
        }
    }

    @Test fun missingElevationsAndCliffEdgesDoNotTurnIntoRoadGrades() {
        val road = scene(listOf(GeoPoint(36.0, -112.0), GeoPoint(36.02, -112.0)), TransportMode.BUS)
        val route = road.routes.single()
        val ep = road.timeline.episodes.single() as com.traveler.feature.map.story.StoryEpisode.MovementEpisode
        val ramp = route.copy(
            xyz = route.points.mapIndexed { i, p -> EarthGeometry.position(p, i * 8.0) },
            uncertainEdges = route.uncertainEdges.indices.map { it in 18..26 }
        )
        val profile = RoadProfile(ramp, 5.0, ep.headingTrack)
        val length = route.distances.last()
        assertEquals(0.0, profile.slope(length * .5), 1e-9)
        assertTrue(profile.slope(length * .2) > 0.0)
        assertEquals(0.0, profile.slope(length), 1e-9)
    }

    @Test fun bankLowersTheInsideWing() {
        // Around the outward Earth normal, a clockwise/right turn is negative.
        val up=EarthGeometry.position(GeoPoint(0.0,0.0)).unit()
        val north=EarthGeometry.forward(GeoPoint(0.0,0.0),0.0)
        val east=EarthGeometry.forward(GeoPoint(0.0,0.0),90.0)
        val turn=atan2(up.dot(north.cross(east)),north.dot(east))
        val pose=VehicleAnimation.pose(TransportMode.AIRPLANE,0.0,0.0,turn)
        val rolledRight=east*cos(pose.roll)+up*sin(pose.roll)
        assertTrue("Right turn must lower the right wing",rolledRight.dot(up)<0)
    }

    @Test fun allModesRemainBoundedVisibleAndDeterministic() {
        for(mode in TransportMode.entries) {
            val mesh=ToyVehicle.mesh(mode,1.2)
            assertEquals(0,mesh.size%21)
            assertTrue(mesh.size/7 in 100..16384)
            assertTrue(mesh.all { it.isFinite() })
            for(i in mesh.indices step 7) assertTrue((0..2).all { abs(mesh[i+it])<4 })
            for(distance in listOf(.0008,.006,.04,2.8)) {
                val scale=VehicleAnimation.scale(distance,720,480,mode)
                val projectedUnit=scale/(distance*sqrt(1.13))*480/(2*tan(Math.toRadians(21.0)))
                assertTrue(projectedUnit in 12.0..45.0)
            }
            val a=VehicleAnimation.pose(mode,1.2,.1,.2)
            VehicleAnimation.pose(mode,10.0,-.1,-.2)
            assertEquals(a,VehicleAnimation.pose(mode,1.2,.1,.2))
            assertNotEquals(a,VehicleAnimation.pose(mode,1.4,.1,.2))
            assertEquals(0.0,VehicleAnimation.pose(mode,20.0,0.0,0.0,false).bounce,0.0)
        }
    }
}
