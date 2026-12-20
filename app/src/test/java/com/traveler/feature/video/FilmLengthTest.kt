package com.traveler.feature.video

import org.junit.Test

class FilmLengthTest {
    @Test fun preflightChecksRealTimeIncludingTitleMusicAndPhotoHolds() {
        check(filmLengthWarning(3600f) == null)
        check(filmLengthWarning(3599.95f) == null)
        check(filmLengthWarning(3600.01f) != null)
        for (invalid in listOf(-1f,0f,Float.NaN,Float.POSITIVE_INFINITY)) {
            check(filmLengthWarning(invalid) != null)
        }
    }
}
