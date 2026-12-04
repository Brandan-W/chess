package client;

import java.io.IOException;
import java.util.Locale;
import java.util.Scanner;

public class ChessClient {
    enum State { SIGNED_OUT, SIGNED_IN, IN_GAME, QUIT }
    private final Scanner scanner = new Scanner(System.in);
    private final SessionHandler session;
    private final GameplayHandler gameplay;
    private volatile State state = State.SIGNED_OUT;

    public ChessClient(ServerFacade facade) {
        session = new SessionHandler(this, facade);
        gameplay = new GameplayHandler(this, facade);
    }

    State state() { return state; }
    void setState(State state) { this.state = state; }
    GameplayHandler gameplay() { return gameplay; }
    SessionHandler session() { return session; }
    void printHelp() { ClientHelp.printHelp(state, gameplay.isPlayer()); }

    public void run() {
        System.out.println("Welcome to Chess!");
        printHelp();

        try {
            while (state != State.QUIT) {
                printPrompt();

                if (!scanner.hasNextLine()) {
                    break;
                }

                String input = scanner.nextLine().trim();

                if (input.isEmpty()) {
                    continue;
                }

                String[] parts = input.split("\\s+");
                String command = parts[0].toLowerCase(Locale.ROOT);

                try {
                    dispatch(command, parts, input);

                } catch (IOException e) {
                    System.out.println("Error: " + e.getMessage());

                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    System.out.println("Request interrupted.");
                    break;

                } catch (IllegalArgumentException e) {
                    System.out.println(
                            "Invalid input: " + e.getMessage());
                }
            }
        } finally {
            gameplay.leaveOnExit();

            state = State.QUIT;
            gameplay.closeWebSocket();
        }

        System.out.println("Goodbye!");
    }

    private void printPrompt() {
        System.out.print("\n[" + state + "] >>> ");
        System.out.flush();
    }

    private void handleSignedOut(String command, String[] parts)
            throws IOException, InterruptedException {

        switch (command) {
            case "help" -> {
                if (noExtraArguments(parts)) {
                    printHelp();
                }
            }

            case "register" -> session.register(parts);

            case "login" -> session.login(parts);

            case "quit" -> {
                if (noExtraArguments(parts)) {
                    state = State.QUIT;
                }
            }

            default -> System.out.println(
                    "Unknown command. Type help.");
        }
    }

    private void handleSignedIn(
            String command, String[] parts, String input)
            throws IOException, InterruptedException {

        switch (command) {
            case "help" -> {
                if (noExtraArguments(parts)) {
                    printHelp();
                }
            }

            case "list" -> {
                if (noExtraArguments(parts)) {
                    session.listGames();
                }
            }

            case "create" -> session.createGame(input);

            case "join", "play" -> session.joinGame(parts);

            case "observe" -> session.observeGame(parts);

            case "logout" -> {
                if (noExtraArguments(parts)) {
                    session.logout();
                }
            }

            case "quit" -> {
                if (noExtraArguments(parts)) {
                    state = State.QUIT;
                }
            }

            default -> System.out.println(
                    "Unknown command. Type help.");
        }
    }

    private void handleInGame(
            String command, String[] parts)
            throws IOException {

        switch (command) {
            case "help" -> {
                if (noExtraArguments(parts)) {
                    printHelp();
                }
            }

            case "redraw", "board" -> {
                if (noExtraArguments(parts)) {
                    gameplay.drawGameBoard();
                }
            }

            case "move", "make-move" -> gameplay.makeMove(parts);

            case "highlight" -> gameplay.highlightMoves(parts);

            case "leave" -> {
                if (noExtraArguments(parts)) {
                    gameplay.leaveGame();
                }
            }

            case "resign" -> {
                if (noExtraArguments(parts)) {
                    gameplay.resignGame();
                }
            }

            case "quit" -> {
                if (noExtraArguments(parts)) {
                    gameplay.leaveGame();
                    state = State.QUIT;
                }
            }

            default -> System.out.println(
                    "Unknown command. Type help.");
        }
    }

    private boolean noExtraArguments(String[] parts) {
        if (parts.length != 1) {
            System.out.println(
                    "This command does not accept additional arguments.");
            return false;
        }

        return true;
    }

    String prompt(String label) {
        System.out.print(label + ": ");

        if (!scanner.hasNextLine()) {
            state = State.QUIT;
            throw new IllegalArgumentException(
                    "Input ended before the command was completed.");
        }

        return scanner.nextLine().trim();
    }

    private void dispatch(String command, String[] parts, String input) throws IOException, InterruptedException {
        switch (state) {
            case SIGNED_OUT ->
                    handleSignedOut(command, parts);

            case SIGNED_IN ->
                    handleSignedIn(command, parts, input);

            case IN_GAME ->
                    handleInGame(command, parts);

            case QUIT -> {
            }
        }
    }
}
