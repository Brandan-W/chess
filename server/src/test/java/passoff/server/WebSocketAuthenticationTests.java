package passoff.server;

import chess.ChessGame;
import chess.ChessMove;
import chess.ChessPosition;
import org.junit.jupiter.api.*;
import passoff.model.*;
import passoff.websocket.*;
import server.Server;
import websocket.commands.UserGameCommand;

import java.net.URISyntaxException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static websocket.messages.ServerMessage.ServerMessageType.*;

public class WebSocketAuthenticationTests {

    private static Server server;
    private static TestServerFacade serverFacade;
    private static WebsocketTestingEnvironment environment;
    private static Long waitTime;

    private String whiteToken;
    private String blackToken;
    private int gameID;

    @BeforeAll
    static void startServer() throws URISyntaxException {
        server = new Server();

        String port = Integer.toString(server.run(0));

        serverFacade = new TestServerFacade(
                "localhost", port);

        environment = new WebsocketTestingEnvironment(
                "localhost",
                port,
                "/ws",
                TestFactory.getGsonBuilder()
        );

        waitTime = TestFactory.getMessageTime();
    }

    @AfterAll
    static void stopServer() {
        server.stop();
    }

    @BeforeEach
    void setup() {
        serverFacade.clear();

        whiteToken = register("white");
        blackToken = register("black");

        TestCreateResult result = serverFacade.createGame(
                new TestCreateRequest("Authentication Test"),
                whiteToken
        );

        assertEquals(200, serverFacade.getStatusCode());

        gameID = result.getGameID();

        serverFacade.joinPlayer(
                new TestJoinRequest(
                        ChessGame.TeamColor.WHITE, gameID),
                whiteToken
        );

        assertEquals(200, serverFacade.getStatusCode());

        serverFacade.joinPlayer(
                new TestJoinRequest(
                        ChessGame.TeamColor.BLACK, gameID),
                blackToken
        );

        assertEquals(200, serverFacade.getStatusCode());
    }

    @AfterEach
    void disconnectClients() {
        environment.disconnectAll();
    }

    @Test
    @DisplayName("Reject move using another user's token")
    void rejectMoveWithDifferentToken() {
        connectBlack();

        ChessMove move = new ChessMove(
                new ChessPosition(2, 5),
                new ChessPosition(4, 5),
                null
        );

        TestCommand command = new TestCommand(
                whiteToken, gameID, move);

        assertRejected("black", command);
    }

    @Test
    @DisplayName("Reject resignation using another user's token")
    void rejectResignWithDifferentToken() {
        connectBlack();

        TestCommand command = new TestCommand(
                UserGameCommand.CommandType.RESIGN,
                whiteToken,
                gameID
        );

        assertRejected("black", command);
    }

    @Test
    @DisplayName("Reject leave using another user's token")
    void rejectLeaveWithDifferentToken() {
        connectBlack();

        TestCommand command = new TestCommand(
                UserGameCommand.CommandType.LEAVE,
                whiteToken,
                gameID
        );

        assertRejected("black", command);
    }

    @Test
    @DisplayName("Reject switching connection identity")
    void rejectConnectionIdentitySwitch() {
        connectBlack();

        TestCommand command = new TestCommand(
                UserGameCommand.CommandType.CONNECT,
                whiteToken,
                gameID
        );

        assertRejected("black", command);
    }

    @Test
    @DisplayName("Reject switching games on an existing connection")
    void rejectConnectionGameSwitch() {
        connectBlack();

        TestCreateResult result = serverFacade.createGame(
                new TestCreateRequest("Second Game"),
                blackToken
        );

        assertEquals(200, serverFacade.getStatusCode());

        TestCommand command = new TestCommand(
                UserGameCommand.CommandType.CONNECT,
                blackToken,
                result.getGameID()
        );

        assertRejected("black", command);
    }

    @Test
    @DisplayName("Allow valid commands after rejected identity switch")
    void allowValidCommandAfterRejection() {
        connectBlack();

        TestCommand invalidCommand = new TestCommand(
                UserGameCommand.CommandType.CONNECT,
                whiteToken,
                gameID
        );

        assertRejected("black", invalidCommand);

        TestCommand validCommand = new TestCommand(
                UserGameCommand.CommandType.RESIGN,
                blackToken,
                gameID
        );

        var messages = environment.exchange(
                "black",
                validCommand,
                Map.of("black", 1),
                waitTime
        );

        assertEquals(1, messages.get("black").size());

        assertEquals(
                NOTIFICATION,
                messages.get("black").getFirst()
                        .getServerMessageType()
        );
    }

    private String register(String username) {
        TestAuthResult result = serverFacade.register(
                new TestUser(
                        username,
                        "password",
                        username + "@chess.com"
                )
        );

        assertEquals(200, serverFacade.getStatusCode());
        assertNotNull(result.getAuthToken());

        return result.getAuthToken();
    }

    private void connectBlack() {
        TestCommand command = new TestCommand(
                UserGameCommand.CommandType.CONNECT,
                blackToken,
                gameID
        );

        var messages = environment.exchange(
                "black",
                command,
                Map.of("black", 1),
                waitTime
        );

        assertEquals(1, messages.get("black").size());

        assertEquals(
                LOAD_GAME,
                messages.get("black").getFirst()
                        .getServerMessageType()
        );
    }

    private void assertRejected(
            String username,
            TestCommand command) {

        var messages = environment.exchange(
                username,
                command,
                Map.of(username, 1),
                waitTime
        );

        assertEquals(1, messages.get(username).size());

        var message = messages.get(username).getFirst();

        assertEquals(ERROR, message.getServerMessageType());
        assertNotNull(message.getErrorMessage());
    }
}
