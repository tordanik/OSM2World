package org.osm2world;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.runner.RunWith;
import org.junit.runner.Runner;
import org.junit.runner.notification.RunNotifier;
import org.junit.runners.Suite;
import org.junit.runners.model.InitializationError;
import org.teavm.junit.TeaVMTestRunner;

/**
 * Runs the unit tests from the core-jvm module as JavaScript in a browser, using TeaVM.
 * This finds problems caused by differences between TeaVM's class library and that of a regular JVM.
 * <p>
 * This suite requires Google Chrome and only runs if the Maven profile "teavm-tests" is active.
 * <p>
 * All test classes are included by default. If a test cannot work with TeaVM,
 * e.g. because it needs classes from core-jvm, annotate it with JvmOnly.
 */
@RunWith(TeaVMTestSuite.CoreJvmTestRunner.class)
public class TeaVMTestSuite {

	/**
	 * name of the annotation for tests which cannot run on TeaVM.
	 * This is a string because core-jvm's tests are only available if the Maven profile is active.
	 */
	private static final String JVM_ONLY_ANNOTATION = "org.osm2world.test.JvmOnly";

	/** system property for enabling TeaVM's JavaScript tests, set by the Maven profile */
	private static final String TEAVM_JS_PROPERTY = "teavm.junit.js";

	/** creates a {@link TeaVMTestRunner} for each test class, so that the classes themselves don't need annotations */
	public static class CoreJvmTestRunner extends Suite {

		public CoreJvmTestRunner(Class<?> suiteClass) throws Exception {
			super(suiteClass, isEnabled() ? createRunners() : List.of());
		}

		@Override
		public void run(RunNotifier notifier) {
			if (isEnabled()) {
				super.run(notifier);
			} else {
				notifier.fireTestIgnored(getDescription());
			}
		}

		private static boolean isEnabled() {
			return Boolean.getBoolean(TEAVM_JS_PROPERTY);
		}

		private static List<Runner> createRunners()
				throws IOException, URISyntaxException, ClassNotFoundException, InitializationError {

			Class<? extends Annotation> jvmOnly = loadClass(JVM_ONLY_ANNOTATION).asSubclass(Annotation.class);

			// the annotation is part of core-jvm's tests, so its location is also that of the test classes
			URL testLocation = jvmOnly.getProtectionDomain().getCodeSource().getLocation();

			List<Runner> runners = new ArrayList<>();

			for (String className : findTestClassNames(testLocation)) {
				Class<?> testClass = loadClass(className);
				if (!testClass.isAnnotationPresent(jvmOnly) && !Modifier.isAbstract(testClass.getModifiers())) {
					runners.add(new TeaVMTestRunner(testClass));
				}
			}

			return runners;

		}

		private static List<String> findTestClassNames(URL location) throws IOException, URISyntaxException {

			Path path = Path.of(location.toURI());

			// depending on the Maven phase, the tests are available as either a directory or a jar file
			if (Files.isDirectory(path)) {
				return findTestClassNames(path);
			} else {
				try (FileSystem jar = FileSystems.newFileSystem(path)) {
					return findTestClassNames(jar.getPath("/"));
				}
			}

		}

		private static List<String> findTestClassNames(Path root) throws IOException {
			try (Stream<Path> files = Files.walk(root)) {
				return files
						.map(it -> root.relativize(it).toString())
						.filter(it -> it.endsWith("Test.class"))
						.map(it -> it.substring(0, it.length() - ".class".length()).replaceAll("[/\\\\]", "."))
						.sorted()
						.toList();
			}
		}

		/** loads a class without initializing it, because JvmOnly tests may not work outside core-jvm */
		private static Class<?> loadClass(String className) throws ClassNotFoundException {
			return Class.forName(className, false, TeaVMTestSuite.class.getClassLoader());
		}

	}

}
