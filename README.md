# LaunchWrapper Java agent

This agent patches the two Java 9+ incompatibilities described for
`net.minecraft:launchwrapper:1.12` while the classes are being loaded:

* `Launch()` rebuilds its URL list from `java.class.path` when its defining
  loader is not a `URLClassLoader`, then initializes `classLoader`,
  `blackboard`, and the thread context loader.
* `LaunchClassLoader(URL[])` uses the platform class loader as its parent when
  available (Java 9+); Java 8 retains a null parent.
* Forge 1.12.2's `ObjectHolderRef$FinalFieldHelper` and `EnumHelper` look up
  reflection accessors through `sun.reflect`. The agent redirects those
  reflective class names to `jdk.internal.reflect`, where Java 11 keeps them,
  and requests override accessors when Forge writes final registry fields.

Build the self-contained agent jar with:

```sh
./build-agent.sh
```

Add the resulting `target/launchwrapper-java-agent-1.0.2.jar` to the instance's
JVM arguments:

```text
-javaagent:/absolute/path/to/launchwrapper-java-agent-1.0.2.jar
--add-exports=java.base/jdk.internal.reflect=ALL-UNNAMED
--add-opens=java.base/java.lang.reflect=ALL-UNNAMED
--add-opens=java.base/jdk.internal.reflect=ALL-UNNAMED
```

The agent needs to start before LaunchWrapper loads. Startup messages identify
each successful class transformation. These changes only adapt the named
LaunchWrapper and Forge code paths. They do not update Forge's ASM, coremods,
or other Java-internal reflection code.
