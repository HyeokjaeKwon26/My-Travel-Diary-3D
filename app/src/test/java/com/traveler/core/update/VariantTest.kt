package com.traveler.core.update
import org.junit.Test
import kotlinx.serialization.encodeToString
class VariantTest {
    @Test fun compatibility() {
        val id="com.traveler.next"
        val root="https://github.com/"+UpdatePolicy.repository(id)+"/releases/download/v8/"
        val small=UpdateApk(root+"arm.apk",112,"b".repeat(64))
        val both=UpdateRelease(applicationId=id,versionCode=60,versionName="8",minSdk=26,
            apkUrl=root+"all.apk",apkBytes=182,sha256="a".repeat(64),variants=mapOf("arm64-v8a" to small))
        val release=UpdatePolicy.json.decodeFromString<UpdateRelease>(UpdatePolicy.json.encodeToString(both))
        check(UpdatePolicy.select(release,"arm64-v8a").apkBytes==112L)
        check(UpdatePolicy.select(release,"x86_64").apkBytes==182L)
        check(UpdatePolicy.select(release.copy(variants=mapOf("arm64-v8a" to small.copy(apkUrl="https://example.com/a"))),"arm64-v8a").apkBytes==182L)
        check(UpdatePolicy.validRange(10,21,"bytes 10-20/21"))
        check(!UpdatePolicy.validRange(10,21,"bytes 9-20/21"))
        check(!UpdatePolicy.validRange(10,21,"bytes 10-20/29"))
    }
}
