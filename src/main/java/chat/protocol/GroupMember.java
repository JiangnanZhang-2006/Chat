package chat.protocol;

public record GroupMember(String username, String role, boolean online, String color, Avatar avatar) {
    public GroupMember {
        if (username == null) {
            username = "";
        }
        if (role == null) {
            role = "";
        }
        if (color == null) {
            color = "";
        }
        if (avatar == null) {
            avatar = Avatar.NONE;
        }
    }
}
