package chat.protocol;

import java.util.List;

public final class HistoryPage {
    public static final int SIZE = 10;

    private HistoryPage() {}

    public enum Mode { LATEST, BEFORE, AROUND }

    public record Request(long ticket, String conversation, boolean group, Mode mode, long time, String anchor) {
        public Msg message() {
            return Msg.of("history_page").put("ticket", ticket).put("conversation", conversation)
                    .put("group", group).put("mode", mode.name()).put("time", time).put("anchor", anchor);
        }

        public static Request read(Msg msg) {
            String conversation = msg.str("conversation");
            String anchor = msg.str("anchor");
            for (Mode mode : Mode.values()) {
                if (mode.name().equals(msg.str("mode")) && msg.lng("ticket") > 0
                        && !conversation.isEmpty() && conversation.length() <= 64
                        && anchor.length() <= 64 && (mode == Mode.LATEST || !anchor.isEmpty())) {
                    return new Request(msg.lng("ticket"), conversation, msg.bool("group"), mode, msg.lng("time"), anchor);
                }
            }
            return null;
        }

        public Msg result(boolean allowed, boolean found, boolean older, boolean newer) {
            return Msg.of("history_page_result").put("ticket", ticket).put("conversation", conversation)
                    .put("group", group).put("allowed", allowed).put("found", found)
                    .put("older", older).put("newer", newer);
        }
    }

    public record Reply(long ticket, String conversation, boolean group, boolean allowed, boolean found,
                        boolean older, boolean newer, List<ChatRecord> messages, List<GroupLine> lines) {
        public static Reply read(Msg msg) {
            boolean group = msg.bool("group");
            return new Reply(msg.lng("ticket"), msg.str("conversation"), group, msg.bool("allowed"),
                    msg.bool("found"), msg.bool("older"), msg.bool("newer"),
                    group ? List.of() : msg.messages(), group ? msg.lines() : List.of());
        }
    }
}
