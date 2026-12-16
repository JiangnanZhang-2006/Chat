package chat.protocol;

import java.util.List;

public record GroupView(
        String id,
        String name,
        String role,
        boolean disbanded,
        String preview,
        long time,
        int unread,
        List<GroupMember> members) {
    public GroupView {
        if (id == null) {
            id = "";
        }
        if (name == null) {
            name = "";
        }
        if (role == null) {
            role = "";
        }
        if (preview == null) {
            preview = "";
        }
        if (members == null) {
            members = List.of();
        }
    }
}
