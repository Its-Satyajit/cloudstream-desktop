plugins {
    kotlin("jvm")
}

dependencies {
    compileOnly(project(":library"))
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

tasks.jar {
    archiveBaseName.set("archiveorg-provider")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
