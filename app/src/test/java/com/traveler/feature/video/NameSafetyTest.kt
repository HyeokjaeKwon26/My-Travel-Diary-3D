package com.traveler.feature.video
import org.junit.Test
import org.junit.Assert.*
import com.traveler.core.model.Visit
import com.traveler.core.common.geo.GeoPoint

class NameSafetyTest {
    @Test fun landmarksAndHomes() {
        for (n in listOf("63빌딩","제주4·3평화공원","Pier 39","인천공항 제2터미널","맛집","세종문화회관"))
            assertEquals(n, n,ExportPrivacy.label(n))
        for (n in listOf("우리집","회사","직장","집","자택","123 Main Street","서울 강남대로 123","주택 202호","37.1234, 127.4321","부모님 집","inferred_work","길동 3번지 공원"))
            assertEquals(n,"Private place",ExportPrivacy.label(n))
        val v = Visit("id",location=GeoPoint(0.0,0.0),startTimestampEpochMs=0,endTimestampEpochMs=1,
            placeName="Pier 39",placeAddress="test",placeId="home")
        assertEquals("Private place",ExportPrivacy.label(v))
        assertEquals("test",v.placeAddress)
    }
}
