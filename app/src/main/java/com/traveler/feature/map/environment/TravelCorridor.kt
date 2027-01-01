package com.traveler.feature.map.environment

import com.traveler.core.model.TransportMode

/** Limits describe a local inference, never an instruction to invent an entire missing trip. */
internal data class TravelCorridor(val span:Double,val snap:Double,val stretch:Double,val extra:Double) {
    companion object {
        private val street=TravelCorridor(620.0,14.0,1.55,145.0)
        private val foot=TravelCorridor(210.0,8.0,1.56,60.0)
        private val cycle=TravelCorridor(320.0,10.0,1.52,90.0)
        private val rail=TravelCorridor(1450.0,18.0,1.28,200.0)
        private val ferry=TravelCorridor(1900.0,26.0,1.32,360.0)
        fun forMode(mode:TransportMode)=when(mode) {
            TransportMode.CAR,TransportMode.BUS -> street
            TransportMode.TRAIN,TransportMode.SUBWAY -> rail
            TransportMode.FERRY -> ferry
            TransportMode.WALK,TransportMode.RUN -> foot
            TransportMode.BICYCLE -> cycle
            else -> null
        }
    }
}
