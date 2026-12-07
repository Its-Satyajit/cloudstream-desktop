// CloudStream Desktop - Shared Module
// Cross-platform shared business logic and models

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

description = "CloudStream Desktop Shared - cross-platform business logic"

dependencies {
    implementation(project(":library"))
    implementation(libs.kotlin.stdlib)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.flow)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.datetime)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.junit)
}

tasks.withType<Test> {
    useJUnitPlatform()
}