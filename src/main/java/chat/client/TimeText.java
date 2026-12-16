package chat.client;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public final class TimeText {
    private static final DateTimeFormatter BUBBLE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MM/dd");
    private static final DateTimeFormatter YEAR = DateTimeFormatter.ofPattern("yyyy/MM/dd");

    private TimeText() {
    }

    public static String bubble(long epochMilli) {
        if (epochMilli <= 0) {
            return "";
        }
        return Instant.ofEpochMilli(epochMilli).atZone(ZoneId.systemDefault()).format(BUBBLE);
    }

    public static String list(long epochMilli) {
        if (epochMilli <= 0) {
            return "";
        }
        ZoneId zone = ZoneId.systemDefault();
        LocalDate day = Instant.ofEpochMilli(epochMilli).atZone(zone).toLocalDate();
        LocalDate today = LocalDate.now(zone);
        if (day.equals(today)) {
            return Instant.ofEpochMilli(epochMilli).atZone(zone).format(CLOCK);
        }
        if (day.equals(today.minusDays(1))) {
            return "昨天";
        }
        if (day.getYear() == today.getYear()) {
            return day.format(MONTH);
        }
        return day.format(YEAR);
    }
}
