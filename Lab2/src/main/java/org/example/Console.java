package org.example;


// Every method locks on the same object so lines from both threads never get mixed.
public class Console {
    private static final String PROMPT = "> ";
    private static final Object LOCK = new Object();

//  Shows the prompt where the user types.
    public static void prompt() {
        synchronized (LOCK) {
            System.out.print(PROMPT);
            System.out.flush();
        }
    }

//  Prints a line from the main thread (local info or errors).
    public static void info(String text) {
        synchronized (LOCK) {
            System.out.println(text);
        }
    }

    public static void server(String text) {
        event("[server] " + text);
    }

//   Prints a line from the reader thread without breaking the prompt (see server()).
    public static void event(String text) {
        synchronized (LOCK) {
            System.out.print("\r\033[2K");          // go to line start and clear the line
            System.out.println(text);
            System.out.print(PROMPT);
            System.out.flush();
        }
    }
}
