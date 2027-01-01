// Robolectric's Android runtime comes through Gradle (cached, retried, the same repositories as every
// other dependency) and the tests run Robolectric offline against it, so they never download at test
// time (docs/TESTING.md, "Robolectric"). Applied by every module with Robolectric tests.
val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val robolectricRuntime: Configuration = configurations.create("robolectricRuntime")
dependencies { robolectricRuntime(catalog.findLibrary("robolectric-android-all").get()) { isTransitive = false } }
val robolectricRuntimeDir = layout.buildDirectory.dir("robolectric-runtime")
val prepareRobolectricRuntime = tasks.register<Sync>("prepareRobolectricRuntime") {
    from(robolectricRuntime)
    into(robolectricRuntimeDir)
}
tasks.withType<Test>().configureEach {
    dependsOn(prepareRobolectricRuntime)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricRuntimeDir.get().asFile.absolutePath)
    // Robolectric reaches into these JDK internals to emulate Android's file descriptors (Java 17+).
    jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED", "--add-opens=java.base/java.io=ALL-UNNAMED")
}
