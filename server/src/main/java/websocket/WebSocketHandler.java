package websocket;

import io.javalin.websocket.WsConfig;

public class WebSocketHandler {

    public void configure(WsConfig ws) {
        ws.onConnect(ctx -> {
            System.out.println("WebSocket client connected");
        });

        ws.onMessage(ctx -> {
            System.out.println(
                    "WebSocket message received: "
                            + ctx.message()
            );
        });

        ws.onClose(ctx -> {
            System.out.println("WebSocket client disconnected");
        });

        ws.onError(ctx -> {
            System.err.println(
                    "WebSocket connection error"
            );
        });
    }
}
