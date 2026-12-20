package com.traveler.core.media

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.engine.StorySignals
import org.junit.Test

class StoryDiversityTest {
    private val location = GeoPoint(37.4,126.5)
    private val sample = PhotoVisualFeatures(10,760f,.91f,listOf(.2f),category="places",labels=listOf("sky","bridge"))
    @Test fun evidenceRequiresSameNameSceneAndPosition() {
        val candidate=Recognition("North Bridge",.74f)
        val one=Sight(location,"bridge","북교","North Bridge",12,136.0)
        fun name(options:List<Sight>, p:PhotoVisualFeatures=sample) =
            LandmarkEvidence.corroborate(candidate,p,options)?.name
        check(name(listOf(one))==candidate.name)
        check(name(listOf(one.copy(alias="South Bridge")))==null)
        check(name(listOf(one,one.copy(name="another",alias="South Bridge")))==null)
        check(name(listOf(one.copy(distance=200.0)))==null)
        check(name(listOf(one),sample.copy(faceCount=1))==null)
        check(name(listOf(one),sample.copy(labels=listOf("sky")))==null)
    }

    @Test fun labelsAreBoundedAndTopicOptOutDropsSignals() {
        val weights=PhotoTaste.topicWeights(listOf("tower","tower","tower","tower","-bridge","id-1234","Unknown"))
        check(weights==mapOf("topic/tower" to 66,"topic/bridge" to -22))
        check(StorySignals.preference("places",listOf("tower","bridge"),weights)==44)
        check(StorySignals.preference("places",listOf("tower"),emptyMap())==0)
        check(StorySignals.related(0L,0xFFL,sample.labels,sample.labels))
        check(!StorySignals.related(0L,-1L,sample.labels,sample.labels))
    }

    @Test fun fullerVisitAddsDistinctSubjectsAndPreservesManualChoices() {
        val start=1750000000000L
        val stop=Visit("v","Harbor",location=location,startTimestampEpochMs=start,endTimestampEpochMs=start+3600000)
        val cats=listOf("scenery","people","food","activity","places","other")
        val pictures=cats.mapIndexed { index,category ->
            MediaItem("p$index","","pic$index.jpg","image/jpeg",start+index*430000L,TimestampConfidence.EXIF_EXACT,
                location=location,locationConfidence=LocationConfidenceLevel.GPS_EXACT,matchedVisitId="v",
                isRepresentative=index==1,assignedDayIso="2025-06-15",
                visualFeatures=sample.copy(hash=(0x0ff0ff0ff0ff0ffL shl index),category=category,
                    color=listOf(index.toFloat()),labels=listOf(category),faceCount=if(index==1) 1 else 0))
        }
        fun select(p:List<MediaItem>)=PhotoStoryEngine.selectProfiles(listOf(stop),emptyList(),p,StoryDurationProfile.entries,emptyMap())
        val choices=select(pictures)
        check(choices==select(pictures.reversed()))
        val groups=StoryDurationProfile.entries.map { choices.getValue(it.name) }
        check(groups.all { group -> group.any { it.mediaId=="p1" } })
        check(groups[0].size < groups[1].size && groups[1].size < groups[2].size)
        check(groups[2].any { "newSubject" in it.reasons })
    }
}
