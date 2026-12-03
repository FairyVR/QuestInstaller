plugins {
    application
}

application {
    mainClass = "dev.questinstaller.desktop.QuestInstallerApp"
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(17))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

tasks.jar {
    archiveFileName.set("quest-installer-desktop.jar")
    manifest.attributes["Main-Class"] = application.mainClass.get()
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
