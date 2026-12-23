package org.osm2world.test;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a test class which only works on a regular JVM.
 * Such tests are skipped when core-web runs the tests from this module using TeaVM.
 * <p>
 * core-web's TeaVMTestSuite refers to this annotation by its fully qualified name.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface JvmOnly {

	/** the reason why the test does not work with TeaVM */
	String value() default "";

}
