/*******************************************************************************
 * Copyright (c) 2026 Palak Mathur and others.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *     Palak Mathur - issue #952, modern JPDA flags
 *******************************************************************************/
package org.eclipse.jdi.internal.connect;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests for {@link SocketLaunchingConnectorImpl#debugArgs(double, String, boolean, boolean)}
 * and {@link SocketLaunchingConnectorImpl#getTargetJavaVersion(String)}.
 * <p>
 * Regression coverage for issue #952: the connector must emit
 * {@code -agentlib:jdwp=} (not legacy {@code -Xrunjdwp:}) on modern JDKs,
 * and must default to the modern form when the target JDK version cannot
 * be determined, to avoid the JDK 23+ hard failure on {@code -Xnoagent}.
 */
public class SocketLaunchingConnectorImplTests {

	@Rule
	public TemporaryFolder tmp = new TemporaryFolder();

	// --- debugArgs() ----------------------------------------------------

	@Test
	public void testDebugArgs_modernJdk_emitsAgentlibJdwp() {
		String args = SocketLaunchingConnectorImpl.debugArgs(21.0, "localhost:1234", true, false);
		assertTrue(args, args.contains(" -agentlib:jdwp=transport=dt_socket,address=localhost:1234,server=n,suspend=y"));
		assertFalse(args, args.contains("-Xrunjdwp"));
		assertFalse(args, args.contains("-Xnoagent"));
		assertFalse(args, args.contains("-Xdebug"));
		assertFalse(args, args.contains("-Djava.compiler=NONE"));
	}

	@Test
	public void testDebugArgs_unknownVersion_emitsAgentlibJdwp() {
		String args = SocketLaunchingConnectorImpl.debugArgs(0d, "localhost:1234", false, false);
		assertTrue(args, args.contains(" -agentlib:jdwp=transport=dt_socket,address=localhost:1234,server=n,suspend=n"));
		assertFalse(args, args.contains("-Xrunjdwp"));
		assertFalse(args, args.contains("-Xnoagent"));
	}

	@Test
	public void testDebugArgs_jdk14_emitsLegacy() {
		String args = SocketLaunchingConnectorImpl.debugArgs(1.4, "localhost:1234", true, false);
		assertTrue(args, args.contains(" -Xdebug -Xnoagent"));
		assertTrue(args, args.contains(" -Xrunjdwp:transport=dt_socket,address=localhost:1234,server=n,suspend=y"));
		assertFalse(args, args.contains("-agentlib:"));
		assertFalse(args, args.contains("-Djava.compiler=NONE"));
	}

	@Test
	public void testDebugArgs_jdk13_emitsLegacyPlusNoJit() {
		String args = SocketLaunchingConnectorImpl.debugArgs(1.3, "localhost:1234", false, false);
		assertTrue(args, args.contains(" -Djava.compiler=NONE"));
		assertTrue(args, args.contains(" -Xdebug -Xnoagent"));
		assertTrue(args, args.contains(" -Xrunjdwp:transport=dt_socket,address=localhost:1234,server=n,suspend=n"));
		assertFalse(args, args.contains("-agentlib:"));
	}

	@Test
	public void testDebugArgs_virtualThreadsAppendedOnModern() {
		String args = SocketLaunchingConnectorImpl.debugArgs(21.0, "localhost:1234", false, true);
		assertTrue(args, args.endsWith(",includevirtualthreads=y"));
		assertTrue(args, args.contains("-agentlib:jdwp="));
	}

	@Test
	public void testDebugArgs_virtualThreadsAppendedOnLegacy() {
		String args = SocketLaunchingConnectorImpl.debugArgs(1.4, "localhost:1234", false, true);
		assertTrue(args, args.endsWith(",includevirtualthreads=y"));
		assertTrue(args, args.contains("-Xrunjdwp:"));
	}

	// --- getTargetJavaVersion() -----------------------------------------

	@Test
	public void testGetTargetJavaVersion_parsesJdk21Release() throws IOException {
		File home = writeRelease("JAVA_VERSION=\"21.0.4\"\n");
		assertEquals(21.0, SocketLaunchingConnectorImpl.getTargetJavaVersion(home.getAbsolutePath()), 0.0);
	}

	@Test
	public void testGetTargetJavaVersion_parsesJdk8Release() throws IOException {
		File home = writeRelease("JAVA_VERSION=\"1.8.0_392\"\n");
		assertEquals(1.8, SocketLaunchingConnectorImpl.getTargetJavaVersion(home.getAbsolutePath()), 0.0);
	}

	@Test
	public void testGetTargetJavaVersion_missingReleaseFile_returnsZero() throws IOException {
		File home = tmp.newFolder("jdk-empty");
		assertEquals(0d, SocketLaunchingConnectorImpl.getTargetJavaVersion(home.getAbsolutePath()), 0.0);
	}

	@Test
	public void testGetTargetJavaVersion_malformedVersion_returnsZero() throws IOException {
		File home = writeRelease("JAVA_VERSION=\"not-a-number\"\n");
		assertEquals(0d, SocketLaunchingConnectorImpl.getTargetJavaVersion(home.getAbsolutePath()), 0.0);
	}

	@Test
	public void testGetTargetJavaVersion_nullHome_returnsZero() {
		assertEquals(0d, SocketLaunchingConnectorImpl.getTargetJavaVersion(null), 0.0);
	}

	private File writeRelease(String contents) throws IOException {
		File home = tmp.newFolder();
		File release = new File(home, "release");
		Files.write(release.toPath(), contents.getBytes(StandardCharsets.UTF_8));
		return home;
	}
}
