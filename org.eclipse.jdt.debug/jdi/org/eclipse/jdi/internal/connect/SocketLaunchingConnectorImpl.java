/*******************************************************************************
 * Copyright (c) 2000, 2026 IBM Corporation and others.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *     IBM Corporation - initial API and implementation
 *     Ivan Popov - Bug 184211: JDI connectors throw NullPointerException if used separately
 *     			from Eclipse
 *     Microsoft Corporation - supports virtual threads
 *     Palak Mathur - issue #952, modern JPDA flags
 *******************************************************************************/
package org.eclipse.jdi.internal.connect;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.eclipse.debug.core.DebugPlugin;
import org.eclipse.jdi.internal.VirtualMachineImpl;
import org.eclipse.jdi.internal.VirtualMachineManagerImpl;
import org.eclipse.osgi.util.NLS;

import com.sun.jdi.VirtualMachine;
import com.sun.jdi.connect.Connector;
import com.sun.jdi.connect.IllegalConnectorArgumentsException;
import com.sun.jdi.connect.LaunchingConnector;
import com.sun.jdi.connect.VMStartException;

public class SocketLaunchingConnectorImpl extends ConnectorImpl implements
		LaunchingConnector {
	/** Time that a launched VM is given to connect to us. */
	private static final int ACCEPT_TIMEOUT = 10 * 1000;

	/**
	 * Home directory of the SDK or runtime environment used to launch the
	 * application.
	 */
	private String fHome;
	/** Launched VM options. */
	private String fOptions;
	/**
	 * Main class and arguments, or if -jar is an option, the main jar file and
	 * arguments.
	 */
	private String fMain;
	/** All threads will be suspended before execution of main. */
	private boolean fSuspend;
	/** Name of the Java VM launcher. */
	private String fLauncher;
	/**
	 * List of all threads includes virtual threads as well as platform threads.
	 * Virtual threads are a preview feature of the Java platform.
	 * @since 3.20
	 */
	private boolean fIncludeVirtualThreads;

	/**
	 * Creates new SocketAttachingConnectorImpl.
	 */
	public SocketLaunchingConnectorImpl(
			VirtualMachineManagerImpl virtualMachineManager) {
		super(virtualMachineManager);

		// Create communication protocol specific transport.
		SocketTransportImpl transport = new SocketTransportImpl();
		setTransport(transport);
	}

	/**
	 * @return Returns the default arguments.
	 */
	@Override
	public Map<String, Connector.Argument> defaultArguments() {
		HashMap<String, Connector.Argument> arguments = new HashMap<>(6);

		// Home
		StringArgumentImpl strArg = new StringArgumentImpl(
				"home", ConnectMessages.SocketLaunchingConnectorImpl_Home_directory_of_the_SDK_or_runtime_environment_used_to_launch_the_application_1, ConnectMessages.SocketLaunchingConnectorImpl_Home_2, false); //$NON-NLS-1$
		strArg.setValue(System.getProperty("java.home")); //$NON-NLS-1$
		arguments.put(strArg.name(), strArg);

		// Options
		strArg = new StringArgumentImpl(
				"options", ConnectMessages.SocketLaunchingConnectorImpl_Launched_VM_options_3, ConnectMessages.SocketLaunchingConnectorImpl_Options_4, false); //$NON-NLS-1$
		arguments.put(strArg.name(), strArg);

		// Main
		strArg = new StringArgumentImpl(
				"main", ConnectMessages.SocketLaunchingConnectorImpl_Main_class_and_arguments__or_if__jar_is_an_option__the_main_jar_file_and_arguments_5, ConnectMessages.SocketLaunchingConnectorImpl_Main_6, true); //$NON-NLS-1$
		arguments.put(strArg.name(), strArg);

		// Suspend
		BooleanArgumentImpl boolArg = new BooleanArgumentImpl(
				"suspend", ConnectMessages.SocketLaunchingConnectorImpl_All_threads_will_be_suspended_before_execution_of_main_7, ConnectMessages.SocketLaunchingConnectorImpl_Suspend_8, false); //$NON-NLS-1$
		boolArg.setValue(true);
		arguments.put(boolArg.name(), boolArg);

		// Quote
		strArg = new StringArgumentImpl(
				"quote", ConnectMessages.SocketLaunchingConnectorImpl_Character_used_to_combine_space_delimited_text_into_a_single_command_line_argument_9, ConnectMessages.SocketLaunchingConnectorImpl_Quote_10, true); //$NON-NLS-1$
		strArg.setValue("\""); //$NON-NLS-1$
		arguments.put(strArg.name(), strArg);

		// Launcher
		strArg = new StringArgumentImpl(
				"vmexec", ConnectMessages.SocketLaunchingConnectorImpl_Name_of_the_Java_VM_launcher_11, ConnectMessages.SocketLaunchingConnectorImpl_Launcher_12, true); //$NON-NLS-1$
		strArg.setValue("java"); //$NON-NLS-1$
		arguments.put(strArg.name(), strArg);

		// Include Virtual Threads
		BooleanArgumentImpl vthreadsArg = new BooleanArgumentImpl(
				"includevirtualthreads", ConnectMessages.SocketLaunchingConnectorImpl_Include_virtual_threads_17, ConnectMessages.SocketLaunchingConnectorImpl_IncludeVirtualThreads_18, false); //$NON-NLS-1$
		vthreadsArg.setValue(false);
		arguments.put(vthreadsArg.name(), vthreadsArg);

		return arguments;
	}

	/**
	 * @return Returns a short identifier for the connector.
	 */
	@Override
	public String name() {
		return "com.sun.jdi.CommandLineLaunch"; //$NON-NLS-1$
	}

	/**
	 * @return Returns a human-readable description of this connector and its
	 *         purpose.
	 */
	@Override
	public String description() {
		return ConnectMessages.SocketLaunchingConnectorImpl_Launches_target_using_Sun_Java_VM_command_line_and_attaches_to_it_13;
	}

	/**
	 * Retrieves connection arguments.
	 */
	private void getConnectionArguments(Map<String,? extends Connector.Argument> connectionArgs)
			throws IllegalConnectorArgumentsException {
		String attribute = ""; //$NON-NLS-1$
		try {
			attribute = "home"; //$NON-NLS-1$
			fHome = connectionArgs.get(attribute).value();
			attribute = "options"; //$NON-NLS-1$
			fOptions = connectionArgs.get(attribute).value();
			attribute = "main"; //$NON-NLS-1$
			fMain = connectionArgs.get(attribute)
					.value();
			attribute = "suspend"; //$NON-NLS-1$
			fSuspend = ((Connector.BooleanArgument) connectionArgs
					.get(attribute)).booleanValue();
			attribute = "quote"; //$NON-NLS-1$
			connectionArgs.get(attribute).value();
			attribute = "vmexec"; //$NON-NLS-1$
			fLauncher = connectionArgs.get(attribute).value();
			attribute = "includevirtualthreads"; //$NON-NLS-1$
			fIncludeVirtualThreads = ((Connector.BooleanArgument) connectionArgs
					.get(attribute)).booleanValue();
		} catch (ClassCastException e) {
			throw new IllegalConnectorArgumentsException(
					ConnectMessages.SocketLaunchingConnectorImpl_Connection_argument_is_not_of_the_right_type_14,
					attribute);
		} catch (NullPointerException e) {
			throw new IllegalConnectorArgumentsException(
					ConnectMessages.SocketLaunchingConnectorImpl_Necessary_connection_argument_is_null_15,
					attribute);
		} catch (NumberFormatException e) {
			throw new IllegalConnectorArgumentsException(
					ConnectMessages.SocketLaunchingConnectorImpl_Connection_argument_is_not_a_number_16,
					attribute);
		}
	}

	/* (non-Javadoc)
	 * @see com.sun.jdi.connect.LaunchingConnector#launch(java.util.Map)
	 */
	@Override
	public VirtualMachine launch(Map<String,? extends Connector.Argument> connectionArgs) throws IOException,
			IllegalConnectorArgumentsException, VMStartException {
		getConnectionArguments(connectionArgs);

		// A listening connector is used that waits for a connection of the VM
		// that is started up.
		// Note that port number zero means that a free port is chosen.
		SocketListeningConnectorImpl listenConnector = new SocketListeningConnectorImpl(
				virtualMachineManager());
		Map<String, Connector.Argument> args = listenConnector.defaultArguments();
		((Connector.IntegerArgument) args.get("timeout")).setValue(ACCEPT_TIMEOUT); //$NON-NLS-1$
		String address = listenConnector.startListening(args);

		// String for Executable.
		String execString = fHome + File.separatorChar + "bin" + File.separatorChar + fLauncher; //$NON-NLS-1$

		// Add Debug options. See debugArgs() for version-gating rationale.
		execString += debugArgs(getTargetJavaVersion(fHome), address, fSuspend, fIncludeVirtualThreads);

		// Add User specified options.
		if (fOptions != null) {
			execString += " " + fOptions; //$NON-NLS-1$
		}

		// Add Main class.
		execString += " " + fMain; //$NON-NLS-1$

		// Start VM.
		String[] cmdLine = DebugPlugin.parseArguments(execString);
		Process proc = Runtime.getRuntime().exec(cmdLine);

		// The accept times out if the VM does not connect.
		VirtualMachineImpl virtualMachine;
		try {
			virtualMachine = (VirtualMachineImpl) listenConnector.accept(args);
		} catch (InterruptedIOException e) {
			proc.destroy();
			String message = NLS.bind(ConnectMessages.SocketLaunchingConnectorImpl_VM_did_not_connect_within_given_time___0__ms_1,
					args.get("timeout").value()); //$NON-NLS-1$
			throw new VMStartException(message, proc);
		}

		virtualMachine.setLaunchedProcess(proc);
		return virtualMachine;
	}

	/**
	 * Returns a free port number on localhost, or -1 if unable to find a free
	 * port.
	 *
	 * @return a free port number on localhost, or -1 if unable to find a free
	 *         port
	 * @since 3.2
	 */
	public static int findFreePort() {
		try (ServerSocket socket = new ServerSocket(0)) {
			return socket.getLocalPort();
		} catch (IOException e) {
		}
		return -1;
	}

	/**
	 * Builds the debug-related portion of the launcher command for a target
	 * JVM of the given version. Mirrors {@code StandardVMDebugger#runVMArguments}
	 * in {@code org.eclipse.jdt.launching}, but lives here because
	 * {@code org.eclipse.jdt.debug.jdi} must not depend on that bundle.
	 * <p>
	 * When {@code version} is {@code 0d} (target JDK's release file could not
	 * be parsed), the modern {@code -agentlib:jdwp=} form is used. This is the
	 * safe default: {@code -agentlib:jdwp=} is supported on every JDK &ge; 5,
	 * and emitting the legacy {@code -Xnoagent} on a JDK &ge; 23 would cause
	 * the debuggee to fail with {@code Unrecognized option: -Xnoagent}
	 * (see JDK-8312072).
	 *
	 * @noreference This method is not API; visibility is {@code public} only
	 *              to allow tests in a sibling bundle (which has a separate
	 *              OSGi class loader) to invoke it. The enclosing package is
	 *              {@code x-friends}-restricted in {@code MANIFEST.MF}.
	 */
	public static String debugArgs(double version, String address, boolean suspend, boolean includeVirtualThreads) {
		StringBuilder sb = new StringBuilder();
		if (version > 0d && version < 1.4d) {
			sb.append(" -Djava.compiler=NONE"); //$NON-NLS-1$
		}
		if (version > 0d && version < 1.5d) {
			sb.append(" -Xdebug -Xnoagent"); //$NON-NLS-1$
			sb.append(" -Xrunjdwp:transport=dt_socket,address=").append(address) //$NON-NLS-1$
					.append(",server=n,suspend=").append(suspend ? "y" : "n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		} else {
			sb.append(" -agentlib:jdwp=transport=dt_socket,address=").append(address) //$NON-NLS-1$
					.append(",server=n,suspend=").append(suspend ? "y" : "n"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		}
		if (includeVirtualThreads) {
			sb.append(",includevirtualthreads=y"); //$NON-NLS-1$
		}
		return sb.toString();
	}

	/**
	 * Best-effort parse of {@code JAVA_VERSION} from {@code <home>/release}
	 * (JEP 220, JDK 9+). Returns {@code 0d} when the file is absent or
	 * unparseable, signalling "unknown" to the caller. The caller treats
	 * unknown as modern (&ge; 1.5), which is correct for any JDK actually
	 * shipping the JDI launching connector today.
	 *
	 * @noreference This method is not API; visibility is {@code public} only
	 *              to allow tests in a sibling bundle to invoke it. The
	 *              enclosing package is {@code x-friends}-restricted.
	 */
	public static double getTargetJavaVersion(String home) {
		if (home == null) {
			return 0d;
		}
		Path release = new File(home, "release").toPath(); //$NON-NLS-1$
		try {
			for (String line : Files.readAllLines(release, StandardCharsets.UTF_8)) {
				if (line.startsWith("JAVA_VERSION=")) { //$NON-NLS-1$
					String value = line.substring("JAVA_VERSION=".length()).trim(); //$NON-NLS-1$
					if (value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2) { //$NON-NLS-1$ //$NON-NLS-2$
						value = value.substring(1, value.length() - 1);
					}
					int firstDot = value.indexOf('.');
					int secondDot = firstDot >= 0 ? value.indexOf('.', firstDot + 1) : -1;
					try {
						if (secondDot > firstDot) {
							return Double.parseDouble(value.substring(0, secondDot));
						}
						return Double.parseDouble(value);
					} catch (NumberFormatException e) {
						return 0d;
					}
				}
			}
		} catch (IOException e) {
			// Fall through to 0d.
		}
		return 0d;
	}

}
