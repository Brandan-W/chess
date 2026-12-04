package chess;

import java.util.Collection;

final class EnPassantHelper {
    private EnPassantHelper() {}

    private static boolean lastMoveWasDoublePawnMove(ChessBoard board, ChessMove lastMove) {
        if (lastMove == null) {
            return false;
        }

        ChessPosition start = lastMove.getStartPosition();
        ChessPosition end = lastMove.getEndPosition();
        ChessPiece movedPiece = board.getPiece(end);

        return movedPiece != null
                && movedPiece.getPieceType() == ChessPiece.PieceType.PAWN
                && Math.abs(end.getRow() - start.getRow()) == 2;
    }

    static void addEnPassantMove(ChessBoard board, ChessMove lastMove,
                                 ChessPiece pawn, ChessPosition pawnPosition,
                                  Collection<ChessMove> validMoves) {
        if (!lastMoveWasDoublePawnMove(board, lastMove)) {
            return;
        }

        ChessPosition lastEnd = lastMove.getEndPosition();
        ChessPiece lastPawn = board.getPiece(lastEnd);

        // The pawn that just moved must belong to the other team
        if (lastPawn == null || lastPawn.getTeamColor() == pawn.getTeamColor()) {
            return;
        }

        // The two pawns must now be beside each other
        if (lastEnd.getRow() != pawnPosition.getRow()
                || Math.abs(lastEnd.getColumn() - pawnPosition.getColumn()) != 1) {
            return;
        }

        int direction = pawn.getTeamColor() == ChessGame.TeamColor.WHITE ? 1 : -1;
        ChessPosition destination =
                new ChessPosition(pawnPosition.getRow() + direction, lastEnd.getColumn());
        validMoves.add(new ChessMove(pawnPosition, destination, null));
    }

    static void removeEnPassantPawn(ChessBoard board, ChessPiece piece, ChessMove move) {
        if (piece.getPieceType() != ChessPiece.PieceType.PAWN) {
            return;
        }

        ChessPosition start = move.getStartPosition();
        ChessPosition end = move.getEndPosition();

        // En passant is a diagonal pawn move into an empty square
        if (start.getColumn() == end.getColumn()
                || board.getPiece(end) != null) {
            return;
        }

        ChessPosition capturedPawnPosition =
                new ChessPosition(start.getRow(), end.getColumn());
        ChessPiece capturedPawn = board.getPiece(capturedPawnPosition);

        if (capturedPawn != null
                && capturedPawn.getPieceType() == ChessPiece.PieceType.PAWN
                && capturedPawn.getTeamColor() != piece.getTeamColor()) {

            board.addPiece(capturedPawnPosition, null);
        }
    }
}
