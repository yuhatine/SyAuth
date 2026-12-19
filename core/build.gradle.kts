dependencies {
    implementation(libs.bouncycastle.bcprov)
    implementation(libs.hikari)
    implementation(libs.mysql.connector)
    testRuntimeOnly(libs.sqlite.jdbc)
}
