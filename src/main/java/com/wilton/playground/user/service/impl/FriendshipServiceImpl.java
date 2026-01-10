package com.wilton.playground.user.service.impl;

import static com.wilton.playground.user.domain.Friendship.buildPairKey;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.FriendshipRepository;
import com.wilton.playground.user.service.FriendshipService;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FriendshipServiceImpl implements FriendshipService {
    private final FriendshipRepository friendshipRepository;
    private final PlaygroundUserService playgroundUserService;

    private static final Logger log = LoggerFactory.getLogger(FriendshipServiceImpl.class);

    @Autowired
    public FriendshipServiceImpl(
            FriendshipRepository friendshipRepository, PlaygroundUserService playgroundUserService) {
        this.friendshipRepository = friendshipRepository;
        this.playgroundUserService = playgroundUserService;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<PlaygroundUser> getFriends(Scrollable scrollable, PlaygroundPrincipal principal) {
        Window<Friendship> friendships =
                friendshipRepository
                        .findByFriendshipStatusEqualsAndRequesterIdEqualsOrFriendshipStatusEqualsAndAddresseeIdEquals(
                                FriendshipStatus.ACCEPTED,
                                principal.id(),
                                FriendshipStatus.ACCEPTED,
                                principal.id(),
                                scrollable.position(),
                                scrollable.limit(),
                                scrollable.sort());
        Set<String> userIds = friendships.stream()
                .map(friendship -> principal.id().equals(friendship.getRequesterId())
                        ? friendship.getAddresseeId()
                        : friendship.getRequesterId())
                .collect(Collectors.toSet());
        List<PlaygroundUser> users = playgroundUserService.getUsers(userIds);
        return Window.from(users, friendships::positionAt, friendships.hasNext());
    }

    @Override
    @Transactional
    public Friendship friend(String addresseeId, PlaygroundPrincipal principal) {
        String pairKey = buildPairKey(addresseeId, principal.id());
        Optional<Friendship> existingFriendship = friendshipRepository.findByPairKey(pairKey);

        return existingFriendship.isEmpty()
                ? createFriendship(addresseeId, principal)
                : updateFriendship(existingFriendship.get(), principal);
    }

    private Friendship createFriendship(String addresseeId, PlaygroundPrincipal principal) {
        Friendship friendship = new Friendship();
        friendship.setRequesterId(principal.id());
        friendship.setAddresseeId(addresseeId);
        friendship.setFriendshipStatus(FriendshipStatus.PENDING);
        return friendshipRepository.save(friendship);
    }

    private Friendship updateFriendship(Friendship friendship, PlaygroundPrincipal principal) {
        Friendship updatedFriendship;
        switch (friendship.getFriendshipStatus()) {
            case ACCEPTED -> updatedFriendship = friendship;
            case PENDING -> updatedFriendship = handleAddFriendPendingFriendship(friendship, principal);
            case DECLINED -> updatedFriendship = handleAddFriendDeclinedFriendship(friendship, principal);
            case BLOCKED -> throw new IllegalStateException("User " + friendship.getAddresseeId() + " is blocked");
            default -> updatedFriendship = friendship;
        }
        return updatedFriendship;
    }

    /**
     * If the same person sends the same friend request, do nothing
     * If the other person sends the friend request, auto-accept it
     * @param friendship the existing friendship relationship
     * @param principal the requester
     * @return the friendship
     */
    private Friendship handleAddFriendPendingFriendship(Friendship friendship, PlaygroundPrincipal principal) {
        if (principal.id().equals(friendship.getRequesterId())) {
            return friendship;
        }

        friendship.setFriendshipStatus(FriendshipStatus.ACCEPTED);
        return friendshipRepository.save(friendship);
    }

    /**
     *
     * @param friendship
     * @param principal
     * @return
     */
    private Friendship handleAddFriendDeclinedFriendship(Friendship friendship, PlaygroundPrincipal principal) {
        if (principal.id().equals(friendship.getRequesterId())) {
            friendship.setFriendshipStatus(FriendshipStatus.PENDING);
        } else {
            friendship.setAddresseeId(friendship.getRequesterId());
            friendship.setRequesterId(principal.id());
            friendship.setFriendshipStatus(FriendshipStatus.PENDING);
        }
        return friendshipRepository.save(friendship);
    }

    @Override
    @Transactional
    public Friendship acceptFriendRequest(String requesterId, PlaygroundPrincipal principal) {
        Friendship updatedFriendship = null;

        String pairKey = buildPairKey(requesterId, principal.id());
        Optional<Friendship> friendshipOptional = friendshipRepository.findByPairKey(pairKey);
        if (friendshipOptional.isEmpty()) {
            throw new ResourceNotFoundException("friend_request", "requester", requesterId);
        }

        Friendship existingFriendship = friendshipOptional.get();

        switch (existingFriendship.getFriendshipStatus()) {
            case ACCEPTED -> updatedFriendship = existingFriendship;
            case PENDING -> updatedFriendship = acceptFriendRequestPendingStatus(existingFriendship, principal);
            case DECLINED ->
                throw new IllegalStateException("User " + existingFriendship.getAddresseeId() + " has been declined");
            case BLOCKED ->
                throw new IllegalStateException("User " + existingFriendship.getAddresseeId() + " is blocked");
        }

        return updatedFriendship;
    }

    private Friendship acceptFriendRequestPendingStatus(Friendship friendship, PlaygroundPrincipal principal) {
        if (principal.id().equals(friendship.getAddresseeId())) {
            friendship.setFriendshipStatus(FriendshipStatus.ACCEPTED);
            return friendshipRepository.save(friendship);
        } else {
            return friendship;
        }
    }

    @Override
    @Transactional
    public Friendship declineFriendRequest(String requesterId, PlaygroundPrincipal principal) {
        Friendship updatedFriendship = null;

        String pairKey = buildPairKey(requesterId, principal.id());
        Optional<Friendship> friendshipOptional = friendshipRepository.findByPairKey(pairKey);
        if (friendshipOptional.isEmpty()) {
            throw new ResourceNotFoundException("friend_request", "requester", requesterId);
        }

        Friendship existingFriendship = friendshipOptional.get();

        switch (existingFriendship.getFriendshipStatus()) {
            case ACCEPTED, DECLINED -> updatedFriendship = existingFriendship;
            case PENDING -> updatedFriendship = declineFriendRequestPendingStatus(existingFriendship, principal);
            case BLOCKED ->
                throw new IllegalStateException("User " + existingFriendship.getAddresseeId() + " is blocked");
        }

        return updatedFriendship;
    }

    /**
     * If the person the request is sent to declines the request, set the status to declined
     * If the person is the one who sent the initial request, delete the relationship
     * @param friendship the existing friendship in DB
     * @param principal the user making the request
     * @return updated friendship
     */
    private Friendship declineFriendRequestPendingStatus(Friendship friendship, PlaygroundPrincipal principal) {
        if (principal.id().equals(friendship.getAddresseeId())) {
            friendship.setFriendshipStatus(FriendshipStatus.DECLINED);
            return friendshipRepository.save(friendship);
        } else {
            friendshipRepository.delete(friendship);
            friendship.setFriendshipStatus(FriendshipStatus.DECLINED);
            return friendship;
        }
    }

    @Override
    @Transactional
    public Optional<Friendship> unfriend(String addresseeId, PlaygroundPrincipal principal) {
        String pairKey = buildPairKey(addresseeId, principal.id());
        Optional<Friendship> friendshipOptional = friendshipRepository.findByPairKey(pairKey);
        friendshipOptional.ifPresent(friendshipRepository::delete);
        return friendshipOptional;
    }

    @Override
    public Window<Friendship> getFriendships(
            Set<String> userIds, Scrollable scrollable, PlaygroundPrincipal principal) {
        return friendshipRepository.findByRequesterIdAndAddresseeIdInOrAddresseeIdAndRequesterIdIn(
                principal.id(),
                userIds,
                principal.id(),
                userIds,
                scrollable.position(),
                scrollable.limit(),
                scrollable.sort());
    }
}
