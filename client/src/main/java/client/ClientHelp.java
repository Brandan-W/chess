package client;

final class ClientHelp {
    private ClientHelp() {}

    static void printHelp(ChessClient.State state, boolean player) {

        System.out.println("\nAvailable commands:");

        if (state == ChessClient.State.SIGNED_OUT) {

            System.out.println(
                    "  help                         Show commands");

            System.out.println(
                    "  register                     Create an account");

            System.out.println(
                    "  login                        Log in");

            System.out.println(
                    "  quit                         Exit");

        } else if (state == ChessClient.State.SIGNED_IN) {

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

        } else if (state == ChessClient.State.IN_GAME) {

            System.out.println(
                    "  help                         Show commands");

            System.out.println(
                    "  redraw / board               Redraw the chessboard");

            if (player) {
                System.out.println(
                        "  move <start> <end>           Make a move");

                System.out.println(
                        "  move <start> <end> <piece>   Move with promotion");
            }

            System.out.println(
                    "  highlight <position>         Highlight legal moves");

            System.out.println(
                    "  leave                        Leave the game");

            if (player) {
                System.out.println(
                        "  resign                       Resign from the game");
            }

            System.out.println(
                    "  quit                         Leave and exit");
        }
    }
}
