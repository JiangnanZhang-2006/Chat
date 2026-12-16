package chat.protocol;

public record PersonView(String username, boolean online, String color, Avatar avatar) {
    public PersonView {
        if (username == null) {
            username = "";
        }
        if (color == null) {
            color = "";
        }
        if (avatar == null) {
            avatar = Avatar.NONE;
        }
    }
}
