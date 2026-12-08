package dev.launchwrapper.agent;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public final class AgentSupport {
    private AgentSupport() {}

    public static void initializeLaunch(Object launch) {
        try {
            Class<?> type = launch.getClass();
            ClassLoader system = type.getClassLoader();
            URL[] urls;
            if (system instanceof URLClassLoader) {
                urls = ((URLClassLoader) system).getURLs();
            } else {
                List<URL> list = new ArrayList<URL>();
                String classPath = System.getProperty("java.class.path", "");
                for (String entry : classPath.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
                    if (entry.length() == 0) continue;
                    try { list.add(new File(entry).toURI().toURL()); }
                    catch (MalformedURLException ignored) { }
                }
                urls = list.toArray(new URL[list.size()]);
            }

            Class<?> loaderType = Class.forName("net.minecraft.launchwrapper.LaunchClassLoader", true, system);
            Constructor<?> constructor = loaderType.getConstructor(URL[].class);
            Object launchLoader = constructor.newInstance(new Object[] { urls });
            set(type, launch, "classLoader", launchLoader);
            set(type, launch, "blackboard", new HashMap<String, Object>());
            Thread.currentThread().setContextClassLoader((ClassLoader) launchLoader);
        } catch (Throwable t) {
            throw new RuntimeException("LaunchwrapperAgent could not initialize Launch", t);
        }
    }

    private static void set(Class<?> type, Object target, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    public static ClassLoader platformParent() {
        try {
            return (ClassLoader) ClassLoader.class.getMethod("getPlatformClassLoader").invoke(null);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
