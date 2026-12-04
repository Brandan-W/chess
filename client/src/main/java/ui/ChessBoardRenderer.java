package ui;

import chess.ChessBoard;
import chess.ChessGame;
import chess.ChessMove;
import chess.ChessPiece;
import chess.ChessPosition;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

public class ChessBoardRenderer {

    private static final String RESET = "\u001B[0m";

    // Normal background colors
    private static final String LIGHT = "\u001B[47m";
    private static final String DARK = "\u001B[100m";

    // Highlighted background colors
    private static final String SELECTED = "\u001B[44m";
    private static final String LIGHT_HIGHLIGHT = "\u001B[102m";
    private static final String DARK_HIGHLIGHT = "\u001B[42m";

    // Foreground colors
    private static final String WHITE_PIECE = "\u001B[97m";
    private static final String BLACK_PIECE = "\u001B[30m";

    public void drawBoard(
            ChessBoard board,
            ChessGame.TeamColor perspective) {

        drawBoard(
                board,
                perspective,
                null,
                Set.of()
        );
    }

    public void drawHighlightedBoard(
            ChessBoard board,
            ChessGame.TeamColor perspective,
            ChessPosition selectedPosition,
            Collection<ChessMove> legalMoves) {

        Set<ChessPosition> highlightedPositions =
                new HashSet<>();

        if (legalMoves != null) {
            for (ChessMove move : legalMoves) {
                highlightedPositions.add(
                        move.getEndPosition());
            }
        }

        drawBoard(
                board,
                perspective,
                selectedPosition,
                highlightedPositions
        );
    }

    private void drawBoard(
            ChessBoard board,
            ChessGame.TeamColor perspective,
            ChessPosition selectedPosition,
            Set<ChessPosition> highlightedPositions) {

        boolean whitePerspective =
                perspective == ChessGame.TeamColor.WHITE;

        System.out.println();

        printFiles(whitePerspective);

        for (int displayRow = 0; displayRow < 8; displayRow++) {

            int row = whitePerspective
                    ? 8 - displayRow
                    : displayRow + 1;

            System.out.print(" " + row + " ");

            for (int displayCol = 0; displayCol < 8; displayCol++) {

                int col = whitePerspective
                        ? displayCol + 1
                        : 8 - displayCol;

                ChessPosition position =
                        new ChessPosition(row, col);

                ChessPiece piece =
                        board.getPiece(position);

                // a8 and h1 must be light squares
                boolean lightSquare =
                        (row + col) % 2 != 0;

                String background = getBackground(
                        position,
                        lightSquare,
                        selectedPosition,
                        highlightedPositions
                );

                String foreground = piece != null
                        && piece.getTeamColor()
                        == ChessGame.TeamColor.WHITE
                        ? WHITE_PIECE : BLACK_PIECE;

                System.out.print(
                        background
                                + foreground
                                + " "
                                + pieceSymbol(piece)
                                + " "
                                + RESET
                );
            }

            System.out.println(" " + row);
        }

        printFiles(whitePerspective);
        System.out.println();
    }

    private String getBackground(
            ChessPosition position,
            boolean lightSquare,
            ChessPosition selectedPosition,
            Set<ChessPosition> highlightedPositions) {

        if (position.equals(selectedPosition)) {
            return SELECTED;
        }

        if (highlightedPositions.contains(position)) {
            return lightSquare
                    ? LIGHT_HIGHLIGHT
                    : DARK_HIGHLIGHT;
        }

        return lightSquare ? LIGHT : DARK;
    }

    private void printFiles(boolean whitePerspective) {

        // Match the board's three-character left margin.
        System.out.print("   ");

        for (int i = 0; i < 8; i++) {

            char file = (char) (
                    'a' + (whitePerspective ? i : 7 - i));

            // Each board square is three characters wide.
            System.out.print(" " + file + " ");
        }

        System.out.println();
    }

    private String pieceSymbol(ChessPiece piece) {

        if (piece == null) {
            return " ";
        }

        boolean white =
                piece.getTeamColor() == ChessGame.TeamColor.WHITE;

        return switch (piece.getPieceType()) {
            case KING -> white ? "♔" : "♚";
            case QUEEN -> white ? "♕" : "♛";
            case ROOK -> white ? "♖" : "♜";
            case BISHOP -> white ? "♗" : "♝";
            case KNIGHT -> white ? "♘" : "♞";
            case PAWN -> white ? "♙" : "♟";
        };
    }
}
