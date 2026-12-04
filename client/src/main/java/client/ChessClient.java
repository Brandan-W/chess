package client;

import chess.ChessGame;
import chess.ChessMove;
import chess.ChessPiece;
import chess.ChessPosition;
import model.AuthData;
import model.GameData;
import ui.ChessBoardRenderer;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;
import websocket.messages.ServerMessage;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;

public class ChessClient {

    private enum State {
        SIGNED_OUT,
        SIGNED_IN,
        IN_GAME,
        QUIT
    }

    private final ServerFacade facade;
    private final Scanner scanner;
    private final ChessBoardRenderer renderer;

    private volatile State state;
    private String authToken;
    private String username;

    private List<GameData> displayedGames = List.of();
    private boolean gamesListed = false;

    private WebSocketFacade webSocket;
    private volatile ChessGame currentGame;
    private volatile boolean gameFinished;
    private int currentGameID;
    private ChessGame.TeamColor playerColor;
    private ChessGame.TeamColor boardPerspective =
            ChessGame.TeamColor.WHITE;

    public ChessClient(ServerFacade facade) {
        this.facade = facade;
        this.scanner = new Scanner(System.in);
        this.renderer = new ChessBoardRenderer();
        this.state = State.SIGNED_OUT;
    }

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
            if (webSocket != null && currentGameID > 0) {
                try {
                    webSocket.leave(authToken, currentGameID);
                } catch (IOException ignored) {
                    // Still close the connection if leaving fails.
                }
            }

            state = State.QUIT;
            closeWebSocket();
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

            case "register" -> register(parts);

            case "login" -> login(parts);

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
                    listGames();
                }
            }

            case "create" -> createGame(input);

            case "join", "play" -> joinGame(parts);

            case "observe" -> observeGame(parts);

            case "logout" -> {
                if (noExtraArguments(parts)) {
                    logout();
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
                    drawGameBoard();
                }
            }

            case "move", "make-move" -> makeMove(parts);

            case "highlight" -> highlightMoves(parts);

            case "leave" -> {
                if (noExtraArguments(parts)) {
                    leaveGame();
                }
            }

            case "resign" -> {
                if (noExtraArguments(parts)) {
                    resignGame();
                }
            }

            case "quit" -> {
                if (noExtraArguments(parts)) {
                    leaveGame();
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

    private String prompt(String label) {
        System.out.print(label + ": ");

        if (!scanner.hasNextLine()) {
            state = State.QUIT;
            throw new IllegalArgumentException(
                    "Input ended before the command was completed.");
        }

        return scanner.nextLine().trim();
    }

    private void register(String[] parts)
            throws IOException, InterruptedException {

        if (parts.length != 1 && parts.length != 4) {
            System.out.println(
                    "Usage: register <username> <password> <email>");
            return;
        }

        String user = parts.length == 4
                ? parts[1] : prompt("Username");

        String password = parts.length == 4
                ? parts[2] : prompt("Password");

        String email = parts.length == 4
                ? parts[3] : prompt("Email");

        if (user.isBlank() || password.isBlank() || email.isBlank()) {
            System.out.println(
                    "All registration fields are required.");
            return;
        }

        if (!email.contains("@")
                || email.startsWith("@")
                || email.endsWith("@")) {
            System.out.println(
                    "Please enter a valid email address.");
            return;
        }

        AuthData auth = facade.register(user, password, email);

        signIn(auth);
        System.out.println("Registered successfully!");
    }

    private void login(String[] parts)
            throws IOException, InterruptedException {

        if (parts.length != 1 && parts.length != 3) {
            System.out.println(
                    "Usage: login <username> <password>");
            return;
        }

        String user = parts.length == 3
                ? parts[1] : prompt("Username");

        String password = parts.length == 3
                ? parts[2] : prompt("Password");

        if (user.isBlank() || password.isBlank()) {
            System.out.println(
                    "Username and password are required.");
            return;
        }

        AuthData auth = facade.login(user, password);

        signIn(auth);
        System.out.println("Logged in successfully!");
    }

    private void logout()
            throws IOException, InterruptedException {

        facade.logout(authToken);

        closeWebSocket();

        authToken = null;
        username = null;
        clearGameList();
        state = State.SIGNED_OUT;

        System.out.println("Logged out successfully!");
        printHelp();
    }

    private void clearGameList() {
        displayedGames = List.of();
        gamesListed = false;
    }

    private void listGames()
            throws IOException, InterruptedException {

        clearGameList();

        List<GameData> games = facade.listGames(authToken);
        displayedGames = List.copyOf(games);
        gamesListed = true;

        if (displayedGames.isEmpty()) {
            System.out.println("No games available.");
            return;
        }

        System.out.println("\nAvailable games:");

        for (int i = 0; i < displayedGames.size(); i++) {
            GameData game = displayedGames.get(i);

            String white = game.whiteUsername() == null
                    ? "Available" : game.whiteUsername();

            String black = game.blackUsername() == null
                    ? "Available" : game.blackUsername();

            System.out.printf(
                    "  %d. %s | White: %s | Black: %s%n",
                    i + 1,
                    game.gameName(),
                    white,
                    black
            );
        }
    }

    private void createGame(String input)
            throws IOException, InterruptedException {

        String[] parts = input.split("\\s+", 2);

        String gameName = parts.length == 2
                ? parts[1].trim() : prompt("Game name");

        if (gameName.isBlank()) {
            System.out.println(
                    "Game name cannot be empty.");
            return;
        }

        facade.createGame(authToken, gameName);
        clearGameList();

        System.out.println(
                "Game created successfully! Type list to see games.");
    }

    private void joinGame(String[] parts)
            throws IOException, InterruptedException {

        if (parts.length != 1 && parts.length != 3) {
            System.out.println(
                    "Usage: join <game number> <WHITE|BLACK>");
            return;
        }

        if (!ensureGamesListed()) {
            return;
        }

        String numberInput = parts.length == 3
                ? parts[1] : prompt("Game number");

        int gameNumber = parseGameNumber(numberInput);

        GameData game = findGame(gameNumber);

        if (game == null) {
            System.out.println(
                    "Game number not found. Type list to see games.");
            return;
        }

        String colorInput = parts.length == 3
                ? parts[2] : prompt("Color (WHITE or BLACK)");

        ChessGame.TeamColor color;

        try {
            color = ChessGame.TeamColor.valueOf(
                    colorInput.toUpperCase(Locale.ROOT));

        } catch (IllegalArgumentException e) {
            System.out.println(
                    "Invalid color. Choose WHITE or BLACK.");
            return;
        }

        String occupiedBy = color == ChessGame.TeamColor.WHITE
                ? game.whiteUsername()
                : game.blackUsername();

        if (occupiedBy != null && !occupiedBy.equals(username)) {
            System.out.println(
                    color + " is already occupied by " + occupiedBy
                            + ". Type list to refresh available games.");
            return;
        }

        if (!username.equals(occupiedBy)) {
            facade.joinGame(
                    authToken,
                    color.name(),
                    game.gameID()
            );
        }

        clearGameList();

        enterGame(game.gameID(), color);

        System.out.println(
                "Joined " + game.gameName() + " as " + color + "!");

        printHelp();
    }

    private void observeGame(String[] parts)
            throws IOException, InterruptedException {

        if (parts.length != 1 && parts.length != 2) {
            System.out.println(
                    "Usage: observe <game number>");
            return;
        }

        if (!ensureGamesListed()) {
            return;
        }

        String numberInput = parts.length == 2
                ? parts[1] : prompt("Game number");

        int gameNumber = parseGameNumber(numberInput);

        GameData game = findGame(gameNumber);

        if (game == null) {
            System.out.println(
                    "Game number not found. Type list to see games.");
            return;
        }

        if (username.equals(game.whiteUsername())
                || username.equals(game.blackUsername())) {

            System.out.println(
                    "You already have a player seat in this game. "
                            + "Use join to reconnect as your color.");
            return;
        }

        enterGame(game.gameID(), null);

        clearGameList();

        System.out.println("Observing " + game.gameName());

        printHelp();
    }

    private void enterGame(
            int gameID,
            ChessGame.TeamColor color)
            throws IOException {

        closeWebSocket();

        currentGameID = gameID;
        playerColor = color;

        boardPerspective = color == null
                ? ChessGame.TeamColor.WHITE
                : color;

        currentGame = null;
        gameFinished = false;

        try {
            webSocket = new WebSocketFacade(
                    facade.getServerUrl(),
                    this::handleServerMessage
            );

            state = State.IN_GAME;

            webSocket.connect(authToken, gameID);

        } catch (IOException e) {
            state = State.SIGNED_IN;
            closeWebSocket();
            throw e;
        }
    }

    private void makeMove(String[] parts)
            throws IOException {

        if (playerColor == null) {
            System.out.println(
                    "Observers cannot make moves.");
            return;
        }

        ChessGame game = currentGame;

        if (game == null) {
            System.out.println(
                    "Waiting for the server to load the game.");
            return;
        }

        if (gameFinished || game.isGameOver()) {
            System.out.println("The game is over.");
            return;
        }

        if (game.getTeamTurn() != playerColor) {
            System.out.println("It is not your turn.");
            return;
        }

        if (parts.length != 1
                && parts.length != 3
                && parts.length != 4) {

            System.out.println(
                    "Usage: move <start> <end> [promotion]");
            return;
        }

        String startInput = parts.length >= 3
                ? parts[1] : prompt("Starting position");

        String endInput = parts.length >= 3
                ? parts[2] : prompt("Ending position");

        ChessPosition start = parsePosition(startInput);
        ChessPosition end = parsePosition(endInput);

        if (start.equals(end)) {
            System.out.println(
                    "Starting and ending positions must be different.");
            return;
        }

        ChessPiece piece = game.getBoard().getPiece(start);

        if (piece == null) {
            System.out.println(
                    "There is no piece at " + startInput + ".");
            return;
        }

        if (piece.getTeamColor() != playerColor) {
            System.out.println(
                    "You can only move your own pieces.");
            return;
        }

        ChessPiece.PieceType promotion = null;

        boolean promotionRequired =
                piece.getPieceType() == ChessPiece.PieceType.PAWN
                        && ((playerColor == ChessGame.TeamColor.WHITE
                        && end.getRow() == 8)
                        || (playerColor == ChessGame.TeamColor.BLACK
                        && end.getRow() == 1));

        if (promotionRequired) {
            String promotionInput = parts.length == 4
                    ? parts[3]
                    : prompt("Promote to QUEEN, ROOK, BISHOP, or KNIGHT");

            promotion = parsePromotion(promotionInput);

        } else if (parts.length == 4) {
            System.out.println(
                    "Promotion is only allowed when a pawn "
                            + "reaches the opposite end of the board.");
            return;
        }

        ChessMove move = new ChessMove(
                start,
                end,
                promotion
        );

        // The server validates and executes the move.
        // The local board changes only when LOAD_GAME arrives.
        webSocket.makeMove(
                authToken,
                currentGameID,
                move
        );
    }

    private void highlightMoves(String[] parts) {

        if (parts.length != 1 && parts.length != 2) {
            System.out.println(
                    "Usage: highlight <position>");
            return;
        }

        ChessGame game = currentGame;

        if (game == null) {
            System.out.println(
                    "Waiting for the server to load the game.");
            return;
        }

        if (gameFinished || game.isGameOver()) {
            System.out.println("The game is over.");
            return;
        }

        String positionInput = parts.length == 2
                ? parts[1] : prompt("Piece position");

        ChessPosition position = parsePosition(positionInput);

        ChessPiece piece = game.getBoard().getPiece(position);

        if (piece == null) {
            System.out.println(
                    "There is no piece at " + positionInput + ".");
            return;
        }

        Collection<ChessMove> legalMoves;

        synchronized (game) {
            legalMoves = game.validMoves(position);

            renderer.drawHighlightedBoard(
                    game.getBoard(),
                    boardPerspective,
                    position,
                    legalMoves
            );
        }

        if (legalMoves == null || legalMoves.isEmpty()) {
            System.out.println(
                    "This piece has no legal moves.");
        } else {
            System.out.println(
                    "Blue: selected piece | Green: legal destinations");
        }
    }

    private ChessPosition parsePosition(String input) {

        String value = input.trim().toLowerCase(Locale.ROOT);

        if (!value.matches("[a-h][1-8]")) {
            throw new IllegalArgumentException(
                    "Enter a chess position from a1 to h8.");
        }

        int col = value.charAt(0) - 'a' + 1;
        int row = value.charAt(1) - '0';

        return new ChessPosition(row, col);
    }

    private ChessPiece.PieceType parsePromotion(String input) {

        return switch (input.trim().toUpperCase(Locale.ROOT)) {
            case "Q", "QUEEN" -> ChessPiece.PieceType.QUEEN;

            case "R", "ROOK" -> ChessPiece.PieceType.ROOK;

            case "B", "BISHOP" -> ChessPiece.PieceType.BISHOP;

            case "N", "KNIGHT" -> ChessPiece.PieceType.KNIGHT;

            default -> throw new IllegalArgumentException(
                    "Promotion must be QUEEN, ROOK, BISHOP, or KNIGHT.");
        };
    }

    private void leaveGame() throws IOException {

        if (webSocket != null) {
            webSocket.leave(
                    authToken,
                    currentGameID
            );
        }

        state = State.SIGNED_IN;

        closeWebSocket();
        clearGameList();

        System.out.println("You left the game.");
        printHelp();
    }

    private void resignGame() throws IOException {

        if (playerColor == null) {
            System.out.println(
                    "Observers cannot resign.");
            return;
        }

        ChessGame game = currentGame;

        if (game == null) {
            System.out.println(
                    "Waiting for the server to load the game.");
            return;
        }

        if (gameFinished || game.isGameOver()) {
            System.out.println(
                    "The game is already over.");
            return;
        }

        String confirmation = prompt(
                "Are you sure you want to resign? (yes/no)");

        if (!confirmation.equalsIgnoreCase("yes")
                && !confirmation.equalsIgnoreCase("y")) {

            System.out.println("Resignation cancelled.");
            return;
        }

        webSocket.resign(
                authToken,
                currentGameID
        );
    }

    private void handleServerMessage(ServerMessage message) {

        if (state != State.IN_GAME) {
            return;
        }

        switch (message.getServerMessageType()) {

            case LOAD_GAME -> {
                LoadGameMessage loadMessage =
                        (LoadGameMessage) message;

                currentGame = loadMessage.getGame();

                gameFinished = currentGame.isGameOver();

                System.out.println("\nGame board updated:");

                drawGameBoard();
            }

            case NOTIFICATION -> {
                NotificationMessage notification =
                        (NotificationMessage) message;

                String text = notification.getMessage();

                System.out.println("\n" + text);

                // Resignation is communicated by a notification.
                // Keep the local gameplay state consistent.
                if (text != null) {
                    String lower = text.toLowerCase(Locale.ROOT);

                    if (lower.contains(" resigned.")
                            || lower.startsWith("checkmate!")
                            || lower.startsWith("stalemate!")) {

                        gameFinished = true;
                    }
                }
            }

            case ERROR -> {
                ErrorMessage error =
                        (ErrorMessage) message;

                System.out.println(
                        "\nError: " + error.getErrorMessage());
            }
        }

        printPrompt();
    }

    private void closeWebSocket() {

        if (webSocket != null) {
            webSocket.close();
            webSocket = null;
        }

        currentGame = null;
        currentGameID = 0;
        playerColor = null;
        gameFinished = false;
        boardPerspective = ChessGame.TeamColor.WHITE;
    }

    private boolean ensureGamesListed() {

        if (!gamesListed) {
            System.out.println(
                    "Please type list before selecting a game.");
            return false;
        }

        if (displayedGames.isEmpty()) {
            System.out.println(
                    "No games available. Create a game or refresh the list.");
            return false;
        }

        return true;
    }

    private int parseGameNumber(String value) {

        try {
            int gameNumber = Integer.parseInt(value);

            if (gameNumber <= 0) {
                throw new NumberFormatException();
            }

            return gameNumber;

        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "Game number must be a positive integer.");
        }
    }

    private GameData findGame(int gameNumber) {

        if (gameNumber < 1
                || gameNumber > displayedGames.size()) {
            return null;
        }

        return displayedGames.get(gameNumber - 1);
    }

    private void drawGameBoard() {

        ChessGame game = currentGame;

        if (game == null) {
            System.out.println(
                    "Waiting for the server to load the game.");
            return;
        }

        synchronized (game) {
            renderer.drawBoard(
                    game.getBoard(),
                    boardPerspective
            );

            if (gameFinished || game.isGameOver()) {
                System.out.println("The game is over.");

            } else {
                System.out.println(
                        "Current turn: " + game.getTeamTurn());
            }
        }
    }

    private void signIn(AuthData auth) {

        authToken = auth.authToken();
        username = auth.username();
        clearGameList();
        state = State.SIGNED_IN;

        System.out.println("Welcome, " + username + "!");
        printHelp();
    }

    private void printHelp() {

        System.out.println("\nAvailable commands:");

        if (state == State.SIGNED_OUT) {

            System.out.println(
                    "  help                         Show commands");

            System.out.println(
                    "  register                     Create an account");

            System.out.println(
                    "  login                        Log in");

            System.out.println(
                    "  quit                         Exit");

        } else if (state == State.SIGNED_IN) {

            System.out.println(
                    "  help                         Show commands");

            System.out.println(
                    "  list                         List available games");

            System.out.println(
                    "  create                       Create a game");

            System.out.println(
                    "  join / play                  Join a listed game");

            System.out.println(
                    "  observe                      Observe a listed game");

            System.out.println(
                    "  logout                       Log out");

            System.out.println(
                    "  quit                         Exit");

        } else if (state == State.IN_GAME) {

            System.out.println(
                    "  help                         Show commands");

            System.out.println(
                    "  redraw / board               Redraw the chessboard");

            if (playerColor != null) {
                System.out.println(
                        "  move <start> <end>           Make a move");

                System.out.println(
                        "  move <start> <end> <piece>   Move with promotion");
            }

            System.out.println(
                    "  highlight <position>         Highlight legal moves");

            System.out.println(
                    "  leave                        Leave the game");

            if (playerColor != null) {
                System.out.println(
                        "  resign                       Resign from the game");
            }

            System.out.println(
                    "  quit                         Leave and exit");
        }
    }
}
