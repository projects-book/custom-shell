import org.jline.reader.*;
import org.jline.reader.impl.DefaultParser;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;

import java.io.File;
import java.util.Arrays;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {

        final String[] lastPrefix = {null};
        final boolean[] firstTabPressed = {false};

        class BuiltinCompleter implements Completer {

            private static final String[] BUILTINS = {"echo", "exit"};

            @Override
            public void complete(LineReader reader,
                                 ParsedLine line,
                                 java.util.List<Candidate> candidates) {

                // Only complete first word
                if (line.wordIndex() != 0) {
                    return;
                }

                String partial = line.word();

                java.util.Set<String> seen = new java.util.HashSet<>();

                // Builtins
                for (String cmd : BUILTINS) {
                    if (cmd.startsWith(partial)) {
                        candidates.add(new Candidate(cmd));
                        seen.add(cmd);
                    }
                }

                // External executables from PATH
                String pathEnv = System.getenv("PATH");

                if (pathEnv == null || pathEnv.isEmpty()) {
                    return;
                }

                String[] dirs = pathEnv.split(File.pathSeparator);

                for (String dir : dirs) {

                    File directory = new File(dir);

                    // Skip non-existing or non-directories
                    if (!directory.exists() || !directory.isDirectory()) {
                        continue;
                    }

                    File[] files = directory.listFiles();
                    if (files == null) continue;

                    for (File file : files) {

                        String name = file.getName();

                        if (file.isFile()
                                && file.canExecute()
                                && name.startsWith(partial)
                                && !seen.contains(name)) {

                            candidates.add(new Candidate(name));
                            seen.add(name);
                        }
                    }
                }
            }
        }

        Terminal terminal = TerminalBuilder.builder()
                .system(true)
                .build();

        BuiltinCompleter completer = new BuiltinCompleter();

        LineReader reader = LineReaderBuilder.builder()
                .terminal(terminal)
                .completer(completer)
                .parser(new DefaultParser()
                        .escapeChars(null)
                        .quoteChars(null))
                .option(LineReader.Option.AUTO_MENU, false)
                .option(LineReader.Option.AUTO_LIST, false)
                .option(LineReader.Option.LIST_AMBIGUOUS, false)
                .build();

        reader.setVariable(LineReader.SECONDARY_PROMPT_PATTERN, "$ ");

        reader.getWidgets().put("custom-tab", () -> {

            Buffer buffer = reader.getBuffer();
            String bufferText = buffer.toString();

            ParsedLine parsedLine = reader.getParser()
                    .parse(bufferText, buffer.cursor());

            String prefix = parsedLine.word();

            java.util.List<Candidate> candidates = new java.util.ArrayList<>();
            completer.complete(reader, parsedLine, candidates);

            if (candidates.isEmpty()) {
                reader.getTerminal().writer().print("\u0007");
                reader.getTerminal().flush();
                return true;
            }

            // Extract candidate names
            java.util.List<String> names = new java.util.ArrayList<>();
            for (Candidate c : candidates) {
                names.add(c.value());
            }

            java.util.Collections.sort(names);

            // If exactly one match → complete fully + space
            if (names.size() == 1) {
                buffer.clear();
                buffer.write(names.get(0));
                buffer.write(" ");
                return true;
            }

// Multiple matches → compute LCP
            String lcp = longestCommonPrefix(names);

// Case 1: Can expand further
            if (!lcp.equals(prefix)) {
                buffer.clear();
                buffer.write(lcp);
                firstTabPressed[0] = false;
                lastPrefix[0] = null;
                return true;
            }

// Case 2: No further expansion possible
            if (!prefix.equals(lastPrefix[0]) || !firstTabPressed[0]) {
                // First TAB → bell
                reader.getTerminal().writer().print("\u0007");
                reader.getTerminal().flush();
                firstTabPressed[0] = true;
                lastPrefix[0] = prefix;
                return true;
            }

// Case 3: Second TAB → print matches
            reader.getTerminal().writer().println();
            reader.getTerminal().writer().println(String.join("  ", names));
            reader.getTerminal().writer().print("$ " + prefix);
            reader.getTerminal().flush();

            firstTabPressed[0] = false;
            lastPrefix[0] = null;

            return true;
        });

        reader.getKeyMaps()
                .get(LineReader.MAIN)
                .bind(new Reference("custom-tab"), "\t");

        while (true) {
            String userInput;

            try {
                userInput = reader.readLine("$ ");
            } catch (UserInterruptException e) {
                continue;
            } catch (EndOfFileException e) {
                break;
            }

            String[] parsed = parseInput(userInput);

            if (parsed.length == 0) continue;

            if (userInput.contains("|")) {
                executePipeline(userInput);
                continue;
            }

            RedirectInfo redirectInfo = handleRedirection(parsed);
            String[] commandParts = redirectInfo.commandParts;
            String outputFile = redirectInfo.outputFile;
            String errorFile = redirectInfo.errorFile;
            boolean appendOutput = redirectInfo.appendOutput;
            boolean appendError = redirectInfo.appendError;

            if (commandParts.length == 0) continue;

            String command = commandParts[0];

            if (commandParts.length == 0) {
                continue;
            }


            if (command.equals("type")) {
                performReadCommandsOperation(commandParts);
                continue;
            }

            if (Arrays.asList(exitCommands).contains(command)) {
                System.out.println();
                break;
            }

            if (Arrays.asList(operationCommands).contains(command)) {
                performCommandsOperation(commandParts, outputFile, errorFile, appendOutput, appendError);
            } else {
                executeExternalCommand(commandParts, outputFile, errorFile, appendOutput, appendError);
            }
        }
    }

    public static void executePipeline(String input) {
        String[] segments = input.split("\\|");
        int n = segments.length;
        if (n < 2) return;

        String[][] commands = new String[n][];
        for (int i = 0; i < n; i++) {
            commands[i] = parseInput(segments[i].trim());
        }

        try {
            final byte[] EOF_SENTINEL = new byte[0];

            @SuppressWarnings("unchecked")
            java.util.concurrent.BlockingQueue<byte[]>[] queues =
                    new java.util.concurrent.LinkedBlockingQueue[n - 1];
            for (int i = 0; i < n - 1; i++) {
                queues[i] = new java.util.concurrent.LinkedBlockingQueue<>();
            }

            Thread[] threads = new Thread[n];
            for (int i = 0; i < n; i++) {
                final int idx = i;
                final String[] cmd = commands[idx];
                final java.util.concurrent.BlockingQueue<byte[]> qIn  =
                        (idx == 0)     ? null : queues[idx - 1];
                final java.util.concurrent.BlockingQueue<byte[]> qOut =
                        (idx == n - 1) ? null : queues[idx];

                threads[i] = new Thread(() -> runStage(cmd, qIn, qOut, EOF_SENTINEL));
            }

            for (Thread t : threads) t.start();
            for (Thread t : threads) t.join();

        } catch (Exception e) {
            System.out.println("Error executing pipeline");
        }
    }

    /** Drain an InputStream into a BlockingQueue, then put the EOF sentinel. */
    private static void drainToQueue(java.io.InputStream src,
                                     java.util.concurrent.BlockingQueue<byte[]> q,
                                     byte[] eof) {
        try {
            byte[] buf = new byte[8192];
            int nr;
            while ((nr = src.read(buf)) != -1) {
                byte[] chunk = java.util.Arrays.copyOf(buf, nr);
                q.put(chunk);
            }
        } catch (Exception ignored) {
        } finally {
            try { q.put(eof); } catch (Exception ignored) {}
        }
    }

    /** Feed a BlockingQueue into an OutputStream, stopping on the EOF sentinel. */
    private static void feedFromQueue(java.util.concurrent.BlockingQueue<byte[]> q,
                                      java.io.OutputStream dst,
                                      byte[] eof) {
        try (java.io.OutputStream out = dst) {
            while (true) {
                byte[] chunk = q.take();
                if (chunk == eof) break;
                out.write(chunk);
                out.flush();
            }
        } catch (Exception ignored) {}
    }

    private static void runStage(String[] cmd,
                                 java.util.concurrent.BlockingQueue<byte[]> qIn,
                                 java.util.concurrent.BlockingQueue<byte[]> qOut,
                                 byte[] EOF_SENTINEL) {
        if (isBuiltin(cmd[0])) {
            // Capture builtin output into a ByteArrayOutputStream, then enqueue it.
            java.io.PrintStream oldOut = System.out;
            java.io.InputStream  oldIn  = System.in;
            try {
                // Build an InputStream from qIn for builtins that read stdin
                java.io.InputStream builtinIn = null;
                if (qIn != null) {
                    builtinIn = new java.io.InputStream() {
                        byte[] cur = null; int pos = 0;
                        public int read() throws java.io.IOException {
                            byte[] b = new byte[1];
                            int r = read(b, 0, 1);
                            return r == -1 ? -1 : b[0] & 0xff;
                        }
                        public int read(byte[] b, int off, int len) throws java.io.IOException {
                            while (cur == null || pos >= cur.length) {
                                try {
                                    cur = qIn.take();
                                    pos = 0;
                                    if (cur == EOF_SENTINEL) return -1;
                                } catch (InterruptedException e) { return -1; }
                            }
                            int n = Math.min(len, cur.length - pos);
                            System.arraycopy(cur, pos, b, off, n);
                            pos += n;
                            return n;
                        }
                    };
                    System.setIn(builtinIn);
                }

                java.io.ByteArrayOutputStream capture = null;
                if (qOut != null) {
                    capture = new java.io.ByteArrayOutputStream();
                    System.setOut(new java.io.PrintStream(capture, true));
                }

                runBuiltin(cmd);
                System.out.flush();

                if (capture != null && qOut != null) {
                    byte[] data = capture.toByteArray();
                    if (data.length > 0) qOut.put(data);
                }
            } catch (Exception ignored) {
            } finally {
                System.setOut(oldOut);
                System.setIn(oldIn);
                if (qOut != null) try { qOut.put(EOF_SENTINEL); } catch (Exception ignored) {}
            }
        } else {
            try {
                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.directory(currentDirectory);
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                if (qOut == null) pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                if (qIn  == null) pb.redirectInput(ProcessBuilder.Redirect.INHERIT);

                Process p = pb.start();

                // Feed qIn → process stdin
                Thread feeder = null;
                if (qIn != null) {
                    final java.util.concurrent.BlockingQueue<byte[]> q = qIn;
                    final java.io.OutputStream procIn = p.getOutputStream();
                    feeder = new Thread(() -> feedFromQueue(q, procIn, EOF_SENTINEL));
                    feeder.start();
                }

                // Drain process stdout → qOut
                Thread drainer = null;
                if (qOut != null) {
                    final java.io.InputStream procOut = p.getInputStream();
                    final java.util.concurrent.BlockingQueue<byte[]> q = qOut;
                    drainer = new Thread(() -> drainToQueue(procOut, q, EOF_SENTINEL));
                    drainer.start();
                }

                p.waitFor();
                // Join drainer BEFORE destroyForcibly: the process has exited but its
                // stdout buffer may still have unread bytes. destroyForcibly() closes
                // the pipe, causing drainer to lose any remaining data. Wait for drainer
                // to finish reading everything first, then clean up.
                if (drainer != null) drainer.join();
                p.destroyForcibly();
                if (feeder  != null) feeder.join();

            } catch (Exception e) {
                System.out.println("Error in pipeline stage: " + cmd[0]);
                if (qOut != null) try { qOut.put(EOF_SENTINEL); } catch (Exception ignored) {}
            }
        }
    }

    private static boolean isBuiltin(String cmd) {
        for (String b : operationCommands) if (b.equals(cmd)) return true;
        for (String b : exitCommands) if (b.equals(cmd)) return true;
        return false;
    }

    private static void runBuiltin(String[] cmd) {
        switch (cmd[0]) {
            case "echo":
                if (cmd.length <= 1) {
                    System.out.println();
                } else {
                    for (int i = 1; i < cmd.length; i++) {
                        System.out.print(cmd[i]);
                        if (i < cmd.length - 1) System.out.print(" ");
                    }
                    System.out.println();
                }
                break;
            case "type":
                performReadCommandsOperation(cmd);
                break;
            case "pwd":
                System.out.println(currentDirectory.getAbsolutePath());
                break;
            case "cd":
                performCommandsOperation(cmd, null, null, false, false);
                break;
            default:
                break;
        }
    }

    private static String longestCommonPrefix(java.util.List<String> strings) {

        if (strings.isEmpty()) return "";

        String prefix = strings.get(0);

        for (int i = 1; i < strings.size(); i++) {
            String current = strings.get(i);

            int j = 0;
            while (j < prefix.length() &&
                    j < current.length() &&
                    prefix.charAt(j) == current.charAt(j)) {
                j++;
            }

            prefix = prefix.substring(0, j);

            if (prefix.isEmpty()) break;
        }

        return prefix;
    }


    public static void performReadCommandsOperation(String[] parts) {

        if (parts.length < 2) {
            return;
        }

        String commandToCheck = parts[1];

        // Check exit builtins
        for (String cmd : exitCommands) {
            if (cmd.equals(commandToCheck)) {
                System.out.println(commandToCheck + " is a shell builtin");
                return;
            }
        }

        // Check other builtins
        for (String cmd : operationCommands) {
            if (cmd.equals(commandToCheck)) {
                System.out.println(commandToCheck + " is a shell builtin");
                return;
            }
        }

        // Search in PATH
        String pathEnv = System.getenv("PATH");

        if (pathEnv == null || pathEnv.isEmpty()) {
            System.out.println(commandToCheck + ": not found");
            return;
        }

        String[] directories = pathEnv.split(File.pathSeparator);

        for (String dir : directories) {

            File file = new File(dir, commandToCheck);

            if (file.exists() && file.isFile() && file.canExecute()) {
                System.out.println(commandToCheck + " is " + file.getAbsolutePath());
                return;
            }
        }

        // 4️⃣ Not found anywhere
        System.out.println(commandToCheck + ": not found");
    }

    public static void performCommandsOperation(String[] performSplit, String outputFile, String errorFile, boolean appendOutput, boolean appendError){

        if (errorFile != null) {
            try {
                new java.io.FileOutputStream(errorFile, appendError).close();
            } catch (Exception ignored) {}
        }

        String command = performSplit[0];

        if (command.equals("pwd")) {
            System.out.println(currentDirectory.getAbsolutePath());
            return;
        }

        if (command.equals("cd")) {

            if (performSplit.length < 2) {
                return;
            }

            String path = performSplit[1];
            File targetDir;

            // Handle "~"
            if (path.equals("~")) {
                String home = System.getenv("HOME");

                if (home == null || home.isEmpty()) {
                    System.out.println("cd: " + path + ": No such file or directory");
                    return;
                }

                targetDir = new File(home);
            }
            // Absolute path
            else if (path.startsWith(File.separator)) {
                targetDir = new File(path);
            }
            // Relative path
            else {
                targetDir = new File(currentDirectory, path);
            }

            try {
                targetDir = targetDir.getCanonicalFile();

                if (targetDir.exists() && targetDir.isDirectory()) {
                    currentDirectory = targetDir;
                } else {
                    System.out.println("cd: " + path + ": No such file or directory");
                }

            } catch (Exception e) {
                System.out.println("cd: " + path + ": No such file or directory");
            }

            return;
        }

        if (command.equals("echo")) {

            java.io.PrintStream originalOut = System.out;

            try {
                if (outputFile != null) {
                    System.setOut(new java.io.PrintStream(
                            new java.io.FileOutputStream(outputFile, appendOutput)));
                }

                if (performSplit.length <= 1) {
                    System.out.println();
                } else {
                    for (int i = 1; i < performSplit.length; i++) {
                        System.out.print(performSplit[i]);
                        if (i < performSplit.length - 1) {
                            System.out.print(" ");
                        }
                    }
                    System.out.println();
                }

            } catch (Exception e) {
                System.out.println("Error writing to file");
            } finally {
                System.setOut(originalOut);
            }

            return;
        }
    }

    public static File findExecutable(String command) {

        String pathEnv = System.getenv("PATH");

        if (pathEnv == null || pathEnv.isEmpty()) {
            return null;
        }

        String[] directories = pathEnv.split(File.pathSeparator);

        for (String dir : directories) {

            File file = new File(dir, command);

            if (file.exists() && file.isFile() && file.canExecute()) {
                return file;
            }
        }

        return null;
    }

    public static void executeExternalCommand(String[] parts, String outputFile, String errorFile, boolean appendOutput, boolean appendError) {

        String command = parts[0];

        File executable = findExecutable(command);

        if (executable == null) {
            System.out.println(command + ": not found");
            return;
        }

        try {
            ProcessBuilder pb = new ProcessBuilder(parts);
            pb.directory(currentDirectory);

            // stdout redirection
            if (outputFile != null) {
                if (appendOutput) {
                    pb.redirectOutput(ProcessBuilder.Redirect.appendTo(new File(outputFile)));
                } else {
                    pb.redirectOutput(new File(outputFile));
                }
            } else {
                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            }

            if (errorFile != null) {
                if (appendError) {
                    pb.redirectError(ProcessBuilder.Redirect.appendTo(new File(errorFile)));
                } else {
                    pb.redirectError(new File(errorFile));
                }
            } else {
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            }

            Process process = pb.start();
            process.waitFor();

        } catch (Exception e) {
            System.out.println("Error executing command");
        }
    }

    public static String[] parseInput(String input) {

        java.util.List<String> tokens = new java.util.ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean inSingle = false;
        boolean inDouble = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            // Inside single quotes
            if (inSingle) {
                if (c == '\'') {
                    inSingle = false;
                } else {
                    current.append(c);
                }
                continue;
            }

            // Inside double quotes
            if (inDouble) {

                if (c == '\\') {
                    if (i + 1 < input.length()) {
                        char next = input.charAt(i + 1);

                        if (next == '"' || next == '\\' || next == '$' || next == '`') {
                            current.append(next);
                            i++; // consume next
                        } else {
                            // backslash remains literal
                            current.append('\\');
                        }
                    } else {
                        current.append('\\');
                    }
                    continue;
                }

                if (c == '"') {
                    inDouble = false;
                    continue;
                }

                current.append(c);
                continue;
            }

            // Outside quotes

            if (c == '\'') {
                inSingle = true;
                continue;
            }

            if (c == '"') {
                inDouble = true;
                continue;
            }

            if (c == '\\') {
                if (i + 1 < input.length()) {
                    char next = input.charAt(i + 1);

                    // Outside quotes, backslash escapes ANY character literally
                    current.append(next);
                    i++;
                } else {
                    current.append('\\');
                }
                continue;
            }

            if (Character.isWhitespace(c)) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                continue;
            }

            current.append(c);
        }

        if (current.length() > 0) {
            tokens.add(current.toString());
        }

        return tokens.toArray(new String[0]);
    }

    static class RedirectInfo {
        String[] commandParts;
        String outputFile;
        String errorFile;
        boolean appendOutput;
        boolean appendError;   // NEW
    }

    public static RedirectInfo handleRedirection(String[] parsed) {

        RedirectInfo info = new RedirectInfo();

        java.util.List<String> command = new java.util.ArrayList<>();
        String outputFile = null;
        String errorFile = null;
        boolean appendOutput = false;
        boolean appendError = false;

        for (int i = 0; i < parsed.length; i++) {

            if (parsed[i].equals(">") || parsed[i].equals("1>")) {
                if (i + 1 < parsed.length) {
                    outputFile = parsed[i + 1];
                    appendOutput = false;
                    i++;
                }
            }
            else if (parsed[i].equals(">>") || parsed[i].equals("1>>")) {
                if (i + 1 < parsed.length) {
                    outputFile = parsed[i + 1];
                    appendOutput = true;
                    i++;
                }
            }
            else if (parsed[i].equals("2>")) {
                if (i + 1 < parsed.length) {
                    errorFile = parsed[i + 1];
                    appendError = false;   // overwrite
                    i++;
                }
            }
            else if (parsed[i].equals("2>>")) {
                if (i + 1 < parsed.length) {
                    errorFile = parsed[i + 1];
                    appendError = true;    // 🔥 append
                    i++;
                }
            }
            else {
                command.add(parsed[i]);
            }
        }

        info.commandParts = command.toArray(new String[0]);
        info.outputFile = outputFile;
        info.errorFile = errorFile;
        info.appendOutput = appendOutput;
        info.appendError = appendError;

        return info;
    }

    private static final String[] exitCommands = {"exit", "quit"};

    private static final String[] operationCommands = {"echo", "type", "pwd", "cd"};

    private static final String[] readCommands = {"type"};

    private static File currentDirectory = new File(System.getProperty("user.dir"));

}