import com.lagradost.cloudstream3.gradle.CloudstreamExtension
version = 2
extensions.getByName<CloudstreamExtension>("cloudstream").apply {
    description = "Experimental DramaWave provider; unlocked episodes only; unverified API"
    authors = listOf("binapalawan-collab")
    status = 3
    tvTypes = listOf("TvSeries")
    language = "en"
}
