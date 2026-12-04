package client;

import chess.ChessMove;
import com.google.gson.Gson;
import websocket.commands.MakeMoveCommand;
import websocket.commands.UserGameCommand;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;
import websocket.messages.ServerMessage;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

public class WebSocketFacade implements WebSocket.Listener {

    private final Gson gson = new Gson();
    private final Consumer<ServerMessage> messageHandler;
    private final StringBuilder messageBuffer = new StringBuilder();

    private final WebSocket socket;

    public WebSocketFacade(
            String serverUrl,
            Consumer<ServerMessage> messageHandler)
            throws IOException {

        this.messageHandler = messageHandler;

        String websocketUrl = serverUrl
                .replaceFirst("^https://", "wss://")
                .replaceFirst("^http://", "ws://");

        try {
            socket = HttpClient.newHttpClient()
                    .newWebSocketBuilder()
                    .buildAsync(
                            URI.create(websocketUrl + "/ws"),
                            this
                    )
                    .join();

        } catch (CompletionException e) {
            throw new IOException(
                    "Unable to connect to the WebSocket server.", e);
        }
    }

    public void connect(String authToken, int gameID)
            throws IOException {

        sendCommand(new UserGameCommand(
                UserGameCommand.CommandType.CONNECT,
                authToken,
                gameID
        ));
    }

    public void makeMove(
            String authToken,
            int gameID,
            ChessMove move)
            throws IOException {

        sendCommand(new MakeMoveCommand(
                authToken,
                gameID,
                move
        ));
    }

    public void leave(String authToken, int gameID)
            throws IOException {

        sendCommand(new UserGameCommand(
                UserGameCommand.CommandType.LEAVE,
                authToken,
                gameID
        ));
    }

    public void resign(String authToken, int gameID)
            throws IOException {

        sendCommand(new UserGameCommand(
                UserGameCommand.CommandType.RESIGN,
                authToken,
                gameID
        ));
    }

    public void sendCommand(UserGameCommand command)
            throws IOException {

        if (socket.isOutputClosed()) {
            throw new IOException(
                    "The WebSocket connection is closed.");
        }

        try {
            socket.sendText(
                    gson.toJson(command),
                    true
            ).join();

        } catch (CompletionException e) {
            throw new IOException(
                    "Unable to send WebSocket command.", e);
        }
    }

    @Override
    public void onOpen(WebSocket webSocket) {
        webSocket.request(1);
    }

    @Override
    public CompletionStage<?> onText(
            WebSocket webSocket,
            CharSequence data,
            boolean last) {

        messageBuffer.append(data);

        if (last) {
            String message = messageBuffer.toString();
            messageBuffer.setLength(0);

            try {
                processMessage(message);

            } catch (RuntimeException e) {
                messageHandler.accept(new ErrorMessage(
                        "Unable to process server message."
                ));
            }
        }

        webSocket.request(1);
        return null;
    }

    private void processMessage(String json) {

        ServerMessage message =
                gson.fromJson(json, ServerMessage.class);

        if (message == null
                || message.getServerMessageType() == null) {

            messageHandler.accept(new ErrorMessage(
                    "Invalid message received from server."
            ));

            return;
        }

        ServerMessage decodedMessage =
                switch (message.getServerMessageType()) {

                    case LOAD_GAME ->
                            gson.fromJson(
                                    json, LoadGameMessage.class);

                    case NOTIFICATION ->
                            gson.fromJson(
                                    json, NotificationMessage.class);

                    case ERROR ->
                            gson.fromJson(
                                    json, ErrorMessage.class);
                };

        messageHandler.accept(decodedMessage);
    }

    @Override
    public CompletionStage<?> onClose(
            WebSocket webSocket,
            int statusCode,
            String reason) {

        return null;
    }

    @Override
    public void onError(
            WebSocket webSocket,
            Throwable error) {

        messageHandler.accept(new ErrorMessage(
                "WebSocket connection error: "
                        + error.getMessage()
        ));
    }

    public void close() {

        if (!socket.isOutputClosed()) {
            socket.sendClose(
                    WebSocket.NORMAL_CLOSURE,
                    "Client disconnected"
            );
        }
    }
}
