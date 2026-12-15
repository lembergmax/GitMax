package de.lembergmax.gitmax;

/**
 * Kategorie für Tests, die unter Robolectric laufen. Robolectric trägt beim Start seine eigenen Sicherheits-Anbieter in die JVM ein;
 * Tests, die danach in derselben JVM mit {@code javax.crypto} arbeiten, scheitern. Darum läuft {@code testDebugUnitTest} ohne diese
 * Tests und {@code testDebugUnitTestRobolectric} nur mit ihnen, jedes in einer eigenen JVM.
 */
public interface RunsOnRobolectric {
}
