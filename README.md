# Custom Shell (Java)

A **Unix-like interactive shell implemented in Java** that supports built-in commands, pipelines, tab-completion, redirection, and execution of external programs.

This project demonstrates how operating system shells work internally by implementing:

* command parsing
* process execution
* pipelines
* I/O redirection
* command discovery via `PATH`
* interactive terminal handling

The shell is implemented using **Java** and the **JLine** terminal library.

---

# Features

## Interactive Shell

The shell provides an interactive prompt similar to common Unix shells.

```
$ echo hello
hello
```

---

# Built-in Commands

| Command         | Description                                       |
| --------------- | ------------------------------------------------- |
| `echo`          | Prints arguments to stdout                        |
| `cd`            | Changes the current working directory             |
| `pwd`           | Prints the current directory                      |
| `type`          | Displays whether a command is builtin or external |
| `exit` / `quit` | Exits the shell                                   |

Example:

```
$ type echo
echo is a shell builtin
```

---

# External Command Execution

Commands not recognized as builtins are searched in the system `PATH` and executed.

Example:

```
$ ls
$ grep hello file.txt
```

Execution is handled using Java's **ProcessBuilder**.

---

# Pipelines

The shell supports Unix-style pipelines using `|`.

Example:

```
$ echo hello world | grep hello
hello world
```

Pipeline implementation includes:

* multiple pipeline stages
* concurrent execution
* blocking queues for inter-process communication

---

# Output Redirection

The shell supports standard Unix redirection operators.

| Operator | Meaning         |
| -------- | --------------- |
| `>`      | redirect stdout |
| `>>`     | append stdout   |
| `1>`     | redirect stdout |
| `1>>`    | append stdout   |
| `2>`     | redirect stderr |
| `2>>`    | append stderr   |

Example:

```
$ echo hello > file.txt
$ echo world >> file.txt
```

---

# Command Autocompletion (TAB)

Pressing **TAB** triggers command completion.

Supported completions:

* builtin commands
* executables found in `PATH`

Behavior:

1. If a single match exists → command auto completes (echo & exit)

Example:

```
$ ec<TAB>
echo
```

---

# Quoting and Escaping

The shell supports common quoting behaviors.

### Single Quotes

Everything inside single quotes is treated literally.

```
$ echo 'hello world'
hello world
```

### Double Quotes

Supports escaped characters.

```
$ echo "hello \"world\""
hello "world"
```

### Backslash Escaping

```
$ echo hello\ world
hello world
```

---

# Project Structure

```
custom-shell
│
├── src/main/java
│   └── Main.java
│
├── pom.xml
└── README.md
```

Main components:

| Component           | Responsibility                        |
| ------------------- | ------------------------------------- |
| Command Parser      | Tokenizes user input                  |
| Builtin Handler     | Executes internal commands            |
| Process Executor    | Runs external programs                |
| Pipeline Engine     | Connects processes                    |
| Redirection Handler | Handles stdout/stderr redirection     |
| JLine Integration   | Interactive terminal + tab completion |

---

# Technologies Used

* **Java**
* **JLine** terminal framework
* **Maven** build system

Libraries:

* `org.jline:jline`

---

# Building the Project

Prerequisites:

* Java 17+
* Maven

Build the project:

```
mvn clean package
```

This creates:

```
target/custom-shell.jar
```

---

# Running the Shell

Run the generated jar:

```
java -jar target/custom-shell.jar
```

You will see the shell prompt:

```
$
```

---

# Example Usage

### Builtin Commands

```
$ pwd
/home/user/projects

$ cd ..
$ pwd
/home/user
```

---

### Pipelines

```
$ echo hello world | grep hello
hello world
```

---

### Redirection

```
$ echo hello > file.txt
$ cat file.txt
hello
```

---

### Command Discovery

```
$ type ls
ls is /bin/ls
```

---

# Implementation Highlights

### Pipeline Execution

Pipelines are implemented using:

* `BlockingQueue<byte[]>`
* thread-based pipeline stages
* stream draining and feeding

This allows commands to run concurrently similar to Unix shells.

---

### Builtin Integration

Builtins are executed inside the JVM while still supporting pipelines by capturing output streams.

---

### Terminal Control

The shell uses **JLine** to provide:

* interactive prompt
* custom TAB completion
* terminal control
* line editing

---

# Limitations

This project intentionally implements a **minimal shell**. The following features are not implemented:

* job control (`bg`, `fg`)
* environment variable expansion
* wildcard expansion (`*`)
* command history persistence
* signal handling

---

# Learning Goals

This project demonstrates knowledge of:

* process execution
* inter-process communication
* command parsing
* shell design
* concurrent programming
* Java I/O streams
* terminal handling

---

# Future Improvements

Possible extensions:

* command history
* environment variables
* job control
* wildcard expansion
* scripting support
* improved completion

---

# Inspiration

This project was inspired by the architecture of Unix shells like:

* Bash
* Zsh
* Dash

---

# License

This project is provided for educational purposes.
