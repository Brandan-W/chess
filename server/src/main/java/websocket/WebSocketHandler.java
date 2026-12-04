package websocket;

import chess.ChessGame;
import chess.ChessMove;
import chess.ChessPosition;
import chess.InvalidMoveException;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import dataaccess.AuthDAO;
import dataaccess.DataAccessException;
import dataaccess.GameDAO;
import io.javalin.websocket.WsConfig;
import io.javalin.websocket.WsMessageContext;
import model.AuthData;
import model.GameData;
import websocket.commands.MakeMoveCommand;
import websocket.commands.UserGameCommand;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;

import java.time.Duration;

public class WebSocketHandler {

    private final AuthDAO authDAO;
    private final GameDAO gameDAO;
    private final ConnectionManager connections;
    private final Gson gson = new Gson();

    public WebSocketHandler(AuthDAO authDAO, GameDAO gameDAO) {
        this.authDAO = authDAO;
        this.gameDAO = gameDAO;
        this.connections = new ConnectionManager();
    }

    public void configure(WsConfig ws) {
        ws.onConnect(ctx -> {
            ctx.session.setIdleTimeout(Duration.ofMinutes(60));

            System.out.println("WebSocket client connected");
        });

        ws.onMessage(this::handleMessage);

        ws.onClose(ctx -> {
            connections.removeConnection(ctx);

            System.out.println(
                    "WebSocket client disconnected"
                            + " | Status: " + ctx.status()
                            + " | Reason: " + ctx.reason()
            );
        });

        ws.onError(ctx -> {
            connections.removeConnection(ctx);

            System.err.println(
                    "WebSocket connection error: " + ctx.error()
            );
        });
    }

    private synchronized void handleMessage(WsMessageContext ctx) {
        try {
            UserGameCommand command = gson.fromJson(
                    ctx.message(), UserGameCommand.class);

            if (command == null || command.getCommandType() == null) {
                throw new IllegalArgumentException("Invalid command");
            }

            switch (command.getCommandType()) {
                case CONNECT -> handleConnect(ctx, command);

                case MAKE_MOVE -> handleMakeMove(
                        ctx,
                        gson.fromJson(ctx.message(), MakeMoveCommand.class)
                );

                case LEAVE -> handleLeave(ctx, command);

                case RESIGN -> handleResign(ctx, command);
            }

        } catch (JsonParseException | IllegalArgumentException e) {
            sendError(ctx, "Invalid WebSocket command");
        } catch (DataAccessException e) {
            sendError(ctx, "Database operation failed");
        } catch (Exception e) {
            sendError(ctx, "Unable to process WebSocket command");
        }
    }

    private void handleConnect(
            WsMessageContext ctx,
            UserGameCommand command)
            throws DataAccessException {

        CommandData data = validateCommand(ctx, command, false);

        if (data == null) {
            return;
        }

        GameData game = data.gameData();
        String username = data.username();
        int gameID = game.gameID();

        String role;

        if (username.equals(game.whiteUsername())) {
            role = "WHITE";
        } else if (username.equals(game.blackUsername())) {
            role = "BLACK";
        } else {
            role = "OBSERVER";
        }

        if (!connections.addConnection(gameID, username, ctx)) {
            sendError(ctx,
                    "This connection is already associated with another user or game");
            return;
        }

        connections.sendMessage(
                ctx,
                new LoadGameMessage(game.game())
        );

        String notification = role.equals("OBSERVER")
                ? username + " connected as an observer"
                : username + " connected as " + role;

        connections.broadcastExcept(
                gameID,
                new NotificationMessage(notification),
                ctx
        );
    }

    private void handleMakeMove(
            WsMessageContext ctx,
            MakeMoveCommand command)
            throws DataAccessException {

        CommandData data = validateCommand(ctx, command, true);

        if (data == null) {
            return;
        }

        GameData gameData = data.gameData();
        ChessGame game = gameData.game();
        String username = data.username();
        int gameID = gameData.gameID();

        boolean isWhite = username.equals(gameData.whiteUsername());
        boolean isBlack = username.equals(gameData.blackUsername());

        if (!isWhite && !isBlack) {
            sendError(ctx, "Observers cannot make moves");
            return;
        }

        ChessGame.TeamColor currentTurn = game.getTeamTurn();

        if (game.isGameOver()) {
            sendError(ctx, "The game is already over");
            return;
        }

        boolean correctTurn =
                (currentTurn == ChessGame.TeamColor.WHITE && isWhite)
                || (currentTurn == ChessGame.TeamColor.BLACK && isBlack);

        if (!correctTurn) {
            sendError(ctx, "It is not your turn");
            return;
        }

        ChessMove move = command.getMove();

        if (move == null
                || !isValidPosition(move.getStartPosition())
                || !isValidPosition(move.getEndPosition())) {
            sendError(ctx, "Invalid move");
            return;
        }

        try {
            game.makeMove(move);
        } catch (InvalidMoveException e) {
            sendError(ctx, "Illegal chess move");
            return;
        }

        gameDAO.updateGame(new GameData(
                gameData.gameID(),
                gameData.whiteUsername(),
                gameData.blackUsername(),
                gameData.gameName(),
                game
        ));

        connections.broadcast(
                gameID,
                new LoadGameMessage(game)
        );

        String moveNotification = username + " moved from "
                + positionName(move.getStartPosition())
                + " to "
                + positionName(move.getEndPosition());

        connections.broadcastExcept(
                gameID,
                new NotificationMessage(moveNotification),
                ctx
        );

        notifyGameStatus(gameData, game);
    }

    private void handleLeave(
            WsMessageContext ctx,
            UserGameCommand command)
            throws DataAccessException {

        CommandData data = validateCommand(ctx, command, true);

        if (data == null) {
            return;
        }

        GameData gameData = data.gameData();
        String username = data.username();
        int gameID = gameData.gameID();

        String whiteUsername = gameData.whiteUsername();
        String blackUsername = gameData.blackUsername();

        boolean playerLeft = false;

        if (username.equals(whiteUsername)) {
            whiteUsername = null;
            playerLeft = true;
        }

        if (username.equals(blackUsername)) {
            blackUsername = null;
            playerLeft = true;
        }

        if (playerLeft) {
            gameDAO.updateGame(new GameData(
                    gameID,
                    whiteUsername,
                    blackUsername,
                    gameData.gameName(),
                    gameData.game()
            ));
        }

        connections.removeConnection(ctx);

        connections.broadcastExcept(
                gameID,
                new NotificationMessage(
                        username + " left the game"
                ),
                ctx
        );
    }

    private void handleResign(
            WsMessageContext ctx,
            UserGameCommand command)
            throws DataAccessException {

        CommandData data = validateCommand(ctx, command, true);

        if (data == null) {
            return;
        }

        GameData gameData = data.gameData();
        ChessGame game = gameData.game();
        String username = data.username();
        int gameID = gameData.gameID();

        boolean isWhite = username.equals(gameData.whiteUsername());
        boolean isBlack = username.equals(gameData.blackUsername());

        if (!isWhite && !isBlack) {
            sendError(ctx, "Observers cannot resign");
            return;
        }

        if (game.isGameOver()) {
            sendError(ctx, "The game is already over");
            return;
        }

        game.resign();

        gameDAO.updateGame(new GameData(
                gameID,
                gameData.whiteUsername(),
                gameData.blackUsername(),
                gameData.gameName(),
                game
        ));

        ChessGame.TeamColor winner = isWhite
                ? ChessGame.TeamColor.BLACK
                : ChessGame.TeamColor.WHITE;

        connections.broadcast(
                gameID,
                new NotificationMessage(
                        username + " resigned. " + winner + " wins."
                )
        );
    }

    private CommandData validateCommand(
            WsMessageContext ctx,
            UserGameCommand command,
            boolean requireConnection)
            throws DataAccessException {

        String token = command.getAuthToken();
        Integer gameID = command.getGameID();

        if (token == null || token.isBlank()) {
            sendError(ctx, "Invalid authentication token");
            return null;
        }

        AuthData auth = authDAO.getAuth(token);

        if (auth == null) {
            sendError(ctx, "Unauthorized command");
            return null;
        }

        if (gameID == null || gameID <= 0) {
            sendError(ctx, "Invalid game ID");
            return null;
        }

        GameData gameData = gameDAO.getGame(gameID);

        if (gameData == null) {
            sendError(ctx, "Game not found");
            return null;
        }

        if (requireConnection
                && !connections.isConnected(
                        gameID, auth.username(), ctx)) {

            sendError(ctx,
                    "You are not connected to this game as the authenticated user");
            return null;
        }

        return new CommandData(auth.username(), gameData);
    }

    private void notifyGameStatus(GameData gameData, ChessGame game) {
        ChessGame.TeamColor nextTurn = game.getTeamTurn();

        String playerInCheck =
                nextTurn == ChessGame.TeamColor.WHITE
                        ? gameData.whiteUsername()
                        : gameData.blackUsername();

        String playerName = playerInCheck != null
                ? playerInCheck
                : nextTurn.toString();

        String notification = null;

        if (game.isInCheckmate(nextTurn)) {
            ChessGame.TeamColor winner =
                    nextTurn == ChessGame.TeamColor.WHITE
                            ? ChessGame.TeamColor.BLACK
                            : ChessGame.TeamColor.WHITE;

            notification = "Checkmate! " + playerName
                    + " is in checkmate. " + winner + " wins.";

        } else if (game.isInStalemate(nextTurn)) {
            notification = "Stalemate! The game is a draw.";

        } else if (game.isInCheck(nextTurn)) {
            notification = playerName + " is in check.";
        }

        if (notification != null) {
            connections.broadcast(
                    gameData.gameID(),
                    new NotificationMessage(notification)
            );
        }
    }

    private boolean isValidPosition(ChessPosition position) {
        return position != null
                && position.getRow() >= 1
                && position.getRow() <= 8
                && position.getColumn() >= 1
                && position.getColumn() <= 8;
    }

    private String positionName(ChessPosition position) {
        char column = (char) ('a' + position.getColumn() - 1);
        return String.valueOf(column) + position.getRow();
    }

    private void sendError(
            WsMessageContext ctx,
            String message) {

        connections.sendMessage(
                ctx,
                new ErrorMessage("Error: " + message)
        );
    }

    private record CommandData(
            String username,
            GameData gameData) {
    }
}
