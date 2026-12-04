package client;

import chess.ChessGame;
import model.AuthData;
import model.GameData;
import java.io.IOException;
import java.util.List;
import java.util.Locale;

class SessionHandler {
    private final ChessClient client;
    private final ServerFacade facade;
    private String authToken;
    private String username;
    private List<GameData> displayedGames = List.of();
    private boolean gamesListed;

    SessionHandler(ChessClient client, ServerFacade facade) {
        this.client = client;
        this.facade = facade;
    }

    String authToken() { return authToken; }

    void register(String[] parts)
            throws IOException, InterruptedException {

        if (parts.length != 1 && parts.length != 4) {
            System.out.println(
                    "Usage: register <username> <password> <email>");
            return;
        }

        String user = parts.length == 4
                ? parts[1] : client.prompt("Username");

        String password = parts.length == 4
                ? parts[2] : client.prompt("Password");

        String email = parts.length == 4
                ? parts[3] : client.prompt("Email");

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

    void login(String[] parts)
            throws IOException, InterruptedException {

        if (parts.length != 1 && parts.length != 3) {
            System.out.println(
                    "Usage: login <username> <password>");
            return;
        }

        String user = parts.length == 3
                ? parts[1] : client.prompt("Username");

        String password = parts.length == 3
                ? parts[2] : client.prompt("Password");

        if (user.isBlank() || password.isBlank()) {
            System.out.println(
                    "Username and password are required.");
            return;
        }

        AuthData auth = facade.login(user, password);

        signIn(auth);
        System.out.println("Logged in successfully!");
    }

    void logout()
            throws IOException, InterruptedException {

        facade.logout(authToken);

        client.gameplay().closeWebSocket();

        authToken = null;
        username = null;
        clearGameList();
        client.setState(ChessClient.State.SIGNED_OUT);

        System.out.println("Logged out successfully!");
        client.printHelp();
    }

    void clearGameList() {
        displayedGames = List.of();
        gamesListed = false;
    }

    void listGames()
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

    void createGame(String input)
            throws IOException, InterruptedException {

        String[] parts = input.split("\\s+", 2);

        String gameName = parts.length == 2
                ? parts[1].trim() : client.prompt("Game name");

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

    void joinGame(String[] parts)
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
                ? parts[1] : client.prompt("Game number");

        int gameNumber = parseGameNumber(numberInput);

        GameData game = findGame(gameNumber);

        if (game == null) {
            System.out.println(
                    "Game number not found. Type list to see games.");
            return;
        }

        String colorInput = parts.length == 3
                ? parts[2] : client.prompt("Color (WHITE or BLACK)");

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

        client.gameplay().enterGame(game.gameID(), color);

        System.out.println(
                "Joined " + game.gameName() + " as " + color + "!");

        client.printHelp();
    }

    void observeGame(String[] parts)
                    throws IOException {

        if (parts.length != 1 && parts.length != 2) {
            System.out.println(
                    "Usage: observe <game number>");
            return;
        }

        if (!ensureGamesListed()) {
            return;
        }

        String numberInput = parts.length == 2
                ? parts[1] : client.prompt("Game number");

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

        client.gameplay().enterGame(game.gameID(), null);

        clearGameList();

        System.out.println("Observing " + game.gameName());

        client.printHelp();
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

    private void signIn(AuthData auth) {

        authToken = auth.authToken();
        username = auth.username();
        clearGameList();
        client.setState(ChessClient.State.SIGNED_IN);

        System.out.println("Welcome, " + username + "!");
        client.printHelp();
    }
}
