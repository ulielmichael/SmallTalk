package mu.smalltalk.Services;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import mu.smalltalk.Repositories.GroupRepository;
import mu.smalltalk.Repositories.UserRepository;
import mu.smalltalk.Services.GlobalMessageBroadcaster.ChatEvent;
import mu.smalltalk.Services.GlobalMessageBroadcaster.EventType;
import mu.smalltalk.entitis.Group;

/** Groups and private chats, and who belongs to them. */
@Service
public class GroupService {

    public static final int MAX_NAME_LENGTH = 60;

    private final GroupRepository groupRepository;
    private final UserRepository userRepository;
    private final MongoTemplate mongoTemplate;
    private final GlobalMessageBroadcaster broadcaster;

    public GroupService(GroupRepository groupRepository, UserRepository userRepository,
                        MongoTemplate mongoTemplate, GlobalMessageBroadcaster broadcaster) {
        this.groupRepository = groupRepository;
        this.userRepository = userRepository;
        this.mongoTemplate = mongoTemplate;
        this.broadcaster = broadcaster;
    }

    public List<Group> getUserGroups(String userId) {
        return groupRepository.findByUsersContaining(userId).stream()
                .filter(group -> group.getUsers().contains(userId))
                .sorted(Comparator.comparing(Group::getLastMessageAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Group::getName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public Group createGroup(String name, String creatorId, Collection<String> memberIds) {
        String cleanName = name == null ? "" : name.trim();
        if (cleanName.isEmpty() || cleanName.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("Group name must have 1 to " + MAX_NAME_LENGTH + " characters");
        }
        Group group = new Group(UUID.randomUUID().toString(), cleanName, creatorId, false);
        group.addUserId(creatorId);
        existing(memberIds).forEach(group::addUserId);
        groupRepository.insert(group);
        chatsChanged(group.getId(), group.getUsers());
        return group;
    }

    /** Opens the private chat between two users. There is only ever one such chat. */
    public Group openDirectChat(String userId, String otherUserId) {
        if (userId.equals(otherUserId)) {
            throw new IllegalArgumentException("User not found");
        }
        // Made of public ids, because the chat id is visible to both users.
        String id = Stream.of(userId, otherUserId)
                .map(email -> userRepository.findById(email)
                        .orElseThrow(() -> new IllegalArgumentException("User not found")).getPublicId())
                .sorted().collect(Collectors.joining("_", "direct_", ""));
        return groupRepository.findById(id).orElseGet(() -> {
            Group chat = new Group(id, "Private chat", null, true);
            chat.addUserId(userId);
            chat.addUserId(otherUserId);
            try {
                groupRepository.insert(chat);
            } catch (DuplicateKeyException e) {
                return groupRepository.findById(id).orElseThrow();   // both users opened it together
            }
            chatsChanged(id, chat.getUsers());
            return chat;
        });
    }

    public Group addMembers(String groupId, String actingUserId, Collection<String> memberIds) {
        Group group = requireMember(groupId, actingUserId);
        if (!canManage(group, actingUserId)) {
            throw new SecurityException("Only the group owner can add members");
        }
        mongoTemplate.updateFirst(Query.query(Criteria.where("_id").is(groupId)),
                new Update().addToSet("users").each(existing(memberIds).toArray()), Group.class);
        Group updated = groupRepository.findById(groupId).orElseThrow();
        chatsChanged(groupId, updated.getUsers());
        return updated;
    }

    /** Removes a member. Members may remove themselves; only the owner may remove others. */
    public void removeMember(String groupId, String actingUserId, String memberId) {
        Group group = requireMember(groupId, actingUserId);
        if (group.isDirect()) {
            throw new IllegalArgumentException("A private chat cannot be left");
        }
        if (!actingUserId.equals(memberId) && !canManage(group, actingUserId)) {
            throw new SecurityException("Only the group owner can remove members");
        }
        Update update = new Update().pull("users", memberId);
        if (memberId.equals(group.getOwnerId())) {
            group.getUsers().stream().filter(id -> !id.equals(memberId)).findFirst()
                    .ifPresent(next -> update.set("ownerId", next));
        }
        mongoTemplate.updateFirst(Query.query(Criteria.where("_id").is(groupId)), update, Group.class);
        chatsChanged(groupId, group.getUsers());    // includes the removed member
    }

    /** Groups made by the first version have no owner, so any member may manage them. */
    public boolean canManage(Group group, String userId) {
        return !group.isDirect() && (group.getOwnerId() == null || group.getOwnerId().equals(userId));
    }

    /** The other side of a private chat. */
    public String otherUser(String chatId, String userId) {
        Group chat = requireMember(chatId, userId);
        if (!chat.isDirect()) {
            throw new IllegalArgumentException("This is not a private chat");
        }
        return chat.getUsers().stream().filter(id -> !id.equals(userId)).findFirst().orElseThrow();
    }

    Group getGroup(String groupId) {
        return groupRepository.findById(groupId).orElseThrow();
    }

    /** Returns the chat, or fails when the user does not belong to it. */
    public Group requireMember(String groupId, String userId) {
        return groupRepository.findById(groupId)
                .filter(group -> group.getUsers().contains(userId))
                .orElseThrow(() -> new SecurityException("You are not a member of this chat"));
    }

    private Set<String> existing(Collection<String> userIds) {
        Set<String> result = new LinkedHashSet<>();
        userRepository.findAllById(userIds).forEach(user -> result.add(user.getEmail()));
        return result;
    }

    private void chatsChanged(String chatId, Collection<String> userIds) {
        broadcaster.broadcast(new ChatEvent(EventType.CHATS_CHANGED, chatId, null, null), userIds);
    }
}
