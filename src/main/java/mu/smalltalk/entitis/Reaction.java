package mu.smalltalk.entitis;

/** One user's emoji on a message. A user has at most one reaction per message. */
public record Reaction(String userId, String emoji) {
}
