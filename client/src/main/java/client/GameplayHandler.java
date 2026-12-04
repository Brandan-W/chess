package client;

import chess.ChessGame;
import chess.ChessMove;
import chess.ChessPiece;
import chess.ChessPosition;
import ui.ChessBoardRenderer;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;
import websocket.messages.ServerMessage;
import java.io.IOException;
import java.util.Collection;
import java.util.Locale;

class GameplayHandler {
    private final ChessClient client;
    private final ServerFacade facade;
    private final ChessBoardRenderer renderer = new ChessBoardRenderer();
    private WebSocketFacade webSocket;
    private volatile ChessGame currentGame;
    private volatile boolean gameFinished;
    private int currentGameID;
    private ChessGame.TeamColor playerColor;
    private ChessGame.TeamColor boardPerspective =
            ChessGame.TeamColor.WHITE;

    GameplayHandler(ChessClient client, ServerFacade facade) {
        this.client = client;
        this.facade = facade;
    }

    void enterGame(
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

            client.setState(ChessClient.State.IN_GAME);

            webSocket.connect(client.session().authToken(), gameID);

        } catch (IOException e) {
            client.setState(ChessClient.State.SIGNED_IN);
            closeWebSocket();
            throw e;
        }
    }

    void makeMove(String[] parts)
            throws IOException {

        if (playerColor == null) {
            System.out.println(
                    "Observers cannot make moves.");
            return;
        }

        ChessGame game = currentGame;

        if (!canMove(game)) {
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
                ? parts[1] : client.prompt("Starting position");

        String endInput = parts.length >= 3
                ? parts[2] : client.prompt("Ending position");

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
                    : client.prompt("Promote to QUEEN, ROOK, BISHOP, or KNIGHT");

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
                client.session().authToken(),
                currentGameID,
                move
        );
    }

    void highlightMoves(String[] parts) {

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
                ? parts[1] : client.prompt("Piece position");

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

    void leaveGame() throws IOException {

        if (webSocket != null) {
            webSocket.leave(
                    client.session().authToken(),
                    currentGameID
            );
        }

        client.setState(ChessClient.State.SIGNED_IN);

        closeWebSocket();
        client.session().clearGameList();

        System.out.println("You left the game.");
        client.printHelp();
    }

    void resignGame() throws IOException {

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

        String confirmation = client.prompt(
                "Are you sure you want to resign? (yes/no)");

        if (!confirmation.equalsIgnoreCase("yes")
                && !confirmation.equalsIgnoreCase("y")) {

            System.out.println("Resignation cancelled.");
            return;
        }

        webSocket.resign(
                client.session().authToken(),
                currentGameID
        );
    }

    private void handleServerMessage(ServerMessage message) {

        if (client.state() != ChessClient.State.IN_GAME) {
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
                handleNotification((NotificationMessage) message);
            }

            case ERROR -> {
                ErrorMessage error =
                        (ErrorMessage) message;

                System.out.println("\n" + error.getErrorMessage());
            }
        }
    }

    void closeWebSocket() {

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

    void drawGameBoard() {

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

    private boolean canMove(ChessGame game) {
        if (game == null) {
            System.out.println(
                    "Waiting for the server to load the game.");
            return false;
        }

        if (gameFinished || game.isGameOver()) {
            System.out.println("The game is over.");
            return false;
        }

        if (game.getTeamTurn() != playerColor) {
            System.out.println("It is not your turn.");
            return false;
        }

        return true;
    }

    private void handleNotification(NotificationMessage notification) {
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

    boolean isPlayer() { return playerColor != null; }

    void leaveOnExit() {
        if (webSocket != null && currentGameID > 0) {
            try {
                webSocket.leave(client.session().authToken(), currentGameID);
            } catch (IOException ignored) {
                // Still close the connection if leaving fails.
            }
        }
    }
}
