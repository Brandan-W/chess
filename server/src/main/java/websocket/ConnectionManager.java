package websocket;

import com.google.gson.Gson;
import io.javalin.websocket.WsContext;
import websocket.messages.ServerMessage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ConnectionManager {

    private final Map<WsContext, Connection> connections =
            new HashMap<>();

    private final Gson gson = new Gson();

    /**
     * Associates a WebSocket connection with a chess game.
     * Prevents an existing connection from changing its identity.
     */
    public synchronized boolean addConnection(
            int gameID,
            String username,
            WsContext context) {

        Connection existing = connections.get(context);

        if (existing != null) {
            return existing.gameID() == gameID
                    && existing.username().equals(username);
        }

        connections.put(
                context,
                new Connection(gameID, username)
        );

        return true;
    }

    /**
     * Removes a connection when a client leaves or disconnects.
     */
    public synchronized void removeConnection(WsContext context) {
        connections.remove(context);
    }

    /**
     * Returns whether a connection belongs to a particular game.
     */
    public synchronized boolean isConnected(
            int gameID,
            WsContext context) {

        Connection connection = connections.get(context);

        return connection != null
                && connection.gameID() == gameID;
    }

    /**
     * Verifies that a connection belongs to both the specified
     * game and authenticated user.
     */
    public synchronized boolean isConnected(
            int gameID,
            String username,
            WsContext context) {

        Connection connection = connections.get(context);

        return connection != null
                && connection.gameID() == gameID
                && connection.username().equals(username);
    }

    /**
     * Sends a WebSocket message to one client.
     */
    public void sendMessage(
            WsContext context,
            ServerMessage message) {

        sendJson(context, gson.toJson(message));
    }

    /**
     * Sends a message to all connections belonging to a game.
     */
    public void broadcast(
            int gameID,
            ServerMessage message) {

        broadcastExcept(gameID, message, null);
    }

    /**
     * Sends a message to everyone in the game except
     * the specified WebSocket session.
     */
    public void broadcastExcept(
            int gameID,
            ServerMessage message,
            WsContext excludedContext) {

        List<WsContext> recipients = new ArrayList<>();

        synchronized (this) {
            for (var entry : connections.entrySet()) {
                WsContext context = entry.getKey();
                Connection connection = entry.getValue();

                if (connection.gameID() == gameID
                        && (excludedContext == null
                        || !context.session.equals(excludedContext.session))) {
                    recipients.add(context);
                }
            }
        }

        String json = gson.toJson(message);

        for (WsContext context : recipients) {
            sendJson(context, json);
        }
    }

    /**
     * Sends JSON only if the session is still open.
     * A disconnected client should not interrupt
     * broadcasting to other clients.
     */
    private void sendJson(WsContext context, String json) {
        try {
            if (context.session.isOpen()) {
                context.send(json);
            } else {
                removeConnection(context);
            }
        } catch (Exception e) {
            removeConnection(context);
            System.err.println(
                    "Failed to send WebSocket message: "
                            + e.getMessage()
            );
        }
    }

    /**
     * Stores information about a connected user.
     */
    private record Connection(int gameID, String username) {
    }
}
