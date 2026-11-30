package websocket;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import dataaccess.AuthDAO;
import dataaccess.DataAccessException;
import dataaccess.GameDAO;
import io.javalin.websocket.WsConfig;
import io.javalin.websocket.WsMessageContext;
import model.AuthData;
import model.GameData;
import websocket.commands.UserGameCommand;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;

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
        ws.onConnect(ctx ->
                System.out.println("WebSocket client connected"));

        ws.onMessage(this::handleMessage);

        ws.onClose(ctx -> {
            connections.removeConnection(ctx);
            System.out.println("WebSocket client disconnected");
        });

        ws.onError(ctx -> {
            connections.removeConnection(ctx);
            System.err.println("WebSocket connection error");
        });
    }

    private void handleMessage(WsMessageContext ctx) {
        try {
            UserGameCommand command = gson.fromJson(
                    ctx.message(), UserGameCommand.class);

            if (command == null || command.getCommandType() == null) {
                throw new IllegalArgumentException("Invalid command");
            }

            switch (command.getCommandType()) {
                case CONNECT -> handleConnect(ctx, command);

                case MAKE_MOVE, LEAVE, RESIGN ->
                        sendError(ctx,
                                "Command not implemented yet");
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

        String token = command.getAuthToken();
        Integer gameID = command.getGameID();

        if (token == null || token.isBlank()) {
            sendError(ctx, "Invalid authentication token");
            return;
        }

        AuthData auth = authDAO.getAuth(token);

        if (auth == null) {
            sendError(ctx, "Unauthorized connection");
            return;
        }

        if (gameID == null || gameID <= 0) {
            sendError(ctx, "Invalid game ID");
            return;
        }

        GameData game = gameDAO.getGame(gameID);

        if (game == null) {
            sendError(ctx, "Game not found");
            return;
        }

        String username = auth.username();

        // Determine whether the user is a player or observer.
        String role;

        if (username.equals(game.whiteUsername())) {
            role = "WHITE";
        } else if (username.equals(game.blackUsername())) {
            role = "BLACK";
        } else {
            role = "OBSERVER";
        }

        // Register the connection before sending updates.
        connections.addConnection(gameID, username, ctx);

        // Send the current chess game to the connecting client.
        connections.sendMessage(
                ctx,
                new LoadGameMessage(game.game())
        );

        // Notify everyone else in the same game.
        String notification = role.equals("OBSERVER")
                ? username + " connected as an observer"
                : username + " connected as " + role;

        connections.broadcastExcept(
                gameID,
                new NotificationMessage(notification),
                ctx
        );
    }

    private void sendError(
            WsMessageContext ctx,
            String message) {

        connections.sendMessage(
                ctx,
                new ErrorMessage("Error: " + message)
        );
    }
}
