package chat.server.db;

import chat.protocol.HistoryPage;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToLongFunction;

final class HistoryQuery {
    private static final String BEFORE = " AND (time_ms < ? OR (time_ms = ? AND id < ?))";
    private static final String AFTER = " AND (time_ms > ? OR (time_ms = ? AND id > ?))";
    private static final String DESC = " ORDER BY time_ms DESC, id DESC LIMIT ?";
    private static final String ASC = " ORDER BY time_ms ASC, id ASC LIMIT ?";

    record Page<T>(List<T> rows, boolean found, boolean older, boolean newer) {}

    @FunctionalInterface
    interface Reader<T> {
        T read(ResultSet result) throws SQLException;
    }

    private HistoryQuery() {}

    static <T> Page<T> page(Connection connection, String visible, List<String> params, HistoryPage.Request request,
                            Reader<T> reader, ToLongFunction<T> time) throws SQLException {
        if (request.mode() == HistoryPage.Mode.AROUND) {
            List<T> anchor = query(connection, visible + " AND id = ? LIMIT ?", params,
                    List.of(request.anchor(), 1), reader);
            if (anchor.isEmpty()) {
                return new Page<>(List.of(), false, false, false);
            }
            long stamp = time.applyAsLong(anchor.getFirst());
            int beforeCount = HistoryPage.SIZE / 2;
            int afterCount = HistoryPage.SIZE - beforeCount - 1;
            var before = query(connection, visible + BEFORE + DESC, params,
                    boundary(stamp, request.anchor(), beforeCount + 1), reader);
            var after = query(connection, visible + AFTER + ASC, params,
                    boundary(stamp, request.anchor(), afterCount + 1), reader);
            var result = new ArrayList<T>(HistoryPage.SIZE);
            result.addAll(before.subList(0, Math.min(before.size(), beforeCount)).reversed());
            result.add(anchor.getFirst());
            result.addAll(after.subList(0, Math.min(after.size(), afterCount)));
            return new Page<>(result, true, before.size() > beforeCount, after.size() > afterCount);
        }
        int limit = HistoryPage.SIZE;
        boolean before = request.mode() == HistoryPage.Mode.BEFORE;
        var rows = query(connection, visible + (before ? BEFORE : "") + DESC, params,
                before ? boundary(request.time(), request.anchor(), limit + 1) : List.of(limit + 1), reader);
        return new Page<>(List.copyOf(rows.subList(0, Math.min(rows.size(), limit)).reversed()),
                true, rows.size() > limit, false);
    }

    private static List<Object> boundary(long time, String id, int size) {
        return List.of(time, time, id, size);
    }

    static <T> List<T> query(Connection connection, String sql, List<String> params, List<?> extra, Reader<T> reader)
            throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            int index = 1;
            for (String value : params) {
                statement.setString(index++, value);
            }
            for (Object value : extra) {
                statement.setObject(index++, value);
            }
            try (var result = statement.executeQuery()) {
                var rows = new ArrayList<T>();
                while (result.next()) {
                    rows.add(reader.read(result));
                }
                return rows;
            }
        }
    }
}
