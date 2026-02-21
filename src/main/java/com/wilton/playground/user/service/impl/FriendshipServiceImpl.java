package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.notification.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.FriendshipFilterInput;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import com.wilton.playground.user.repository.FriendshipRepository;
import com.wilton.playground.user.service.FriendshipService;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FriendshipServiceImpl implements FriendshipService {
    private final FriendshipRepository friendshipRepository;
    private final PlaygroundUserService playgroundUserService;
    private final NotificationService notificationService;

    private static final Logger log = LoggerFactory.getLogger(FriendshipServiceImpl.class);

    @Autowired
    public FriendshipServiceImpl(
            FriendshipRepository friendshipRepository,
            PlaygroundUserService playgroundUserService,
            NotificationService notificationService) {
        this.friendshipRepository = friendshipRepository;
        this.playgroundUserService = playgroundUserService;
        this.notificationService = notificationService;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Friendship> getFriendships(
            FriendshipFilterInput filter, Scrollable scrollable, PlaygroundPrincipal principal) {
        Specification<Friendship> spec = FriendshipSpecificationBuilder.withFilter(filter, principal.id());
        return friendshipRepository.findBy(spec, query -> query.sortBy(scrollable.sort())
                .limit(scrollable.limit().max())
                .scroll(scrollable.position()));
    }

    @Override
    @Transactional
    public Friendship friend(String addresseeId, PlaygroundPrincipal principal) {
        Optional<Friendship> friendshipRequestedByPrincipal =
                friendshipRepository.findByRequesterIdAndAddresseeId(principal.id(), addresseeId);

        if (friendshipRequestedByPrincipal.isPresent()) {
            return updateFriendshipRequestedByPrincipal(friendshipRequestedByPrincipal.get(), principal);
        }

        Optional<Friendship> friendshipAddressedToPrincipal =
                friendshipRepository.findByRequesterIdAndAddresseeId(addresseeId, principal.id());
        if (friendshipAddressedToPrincipal.isPresent()) {
            return updateFriendshipSentToPrincipal(friendshipAddressedToPrincipal.get(), principal);
        }

        Friendship friendship =
                createAndSaveFriendship(principal.id(), addresseeId, FriendshipStatus.PENDING, new Friendship());
        Map<String, Object> tokenMap = Map.of("requesterDisplayName", principal.displayName());

        notificationService.createNotification(CreateNotificationRequest.builder()
                .template(NotificationTemplate.PENDING_FRIEND_REQUEST)
                .recipientId(friendship.getAddressee().getId())
                .tokenMap(tokenMap)
                .build());
        return friendship;
    }

    /**
     * Handles the case where principal has tried to friend User A
     * 1. ACCEPTED - friend request has already been accepted, do nothing
     * 2. PENDING - principal has already sent the friend request ot User A, do nothing
     * 3. DECLINED - principal has previously declined the friend request - set this to pending
     * 4. BLOCKED - principal has previously blocked the friend request - throw an exception
     * @param friendship
     * @param principal
     * @return
     */
    private Friendship updateFriendshipRequestedByPrincipal(Friendship friendship, PlaygroundPrincipal principal) {
        switch (friendship.getFriendshipStatus()) {
            case DECLINED -> {
                friendship.setFriendshipStatus(FriendshipStatus.PENDING);
                friendship = friendshipRepository.save(friendship);

                Map<String, Object> tokenMap = Map.of("requesterDisplayName", principal.displayName());

                notificationService.createNotification(CreateNotificationRequest.builder()
                        .template(NotificationTemplate.PENDING_FRIEND_REQUEST)
                        .recipientId(friendship.getAddressee().getId())
                        .tokenMap(tokenMap)
                        .build());
                return friendship;
            }
            case BLOCKED ->
                throw new IllegalStateException(
                        "User " + friendship.getAddressee().getId() + " is blocked");
            default -> {
                return friendship;
            }
        }
    }

    /**
     * Handles the case where User A has previously sent a request to the principal
     * 1. ACCEPTED - friend request has already been accepted, do nothing
     * 2. PENDING - accept the existing friend request from User A
     * 3. DECLINED - principal has previously declined the friend request - set this to pending
     * 4. BLOCKED - User A has blocked the principal - throw an exception
     * @param friendship
     * @param principal
     * @return
     */
    private Friendship updateFriendshipSentToPrincipal(Friendship friendship, PlaygroundPrincipal principal) {
        switch (friendship.getFriendshipStatus()) {
            case PENDING -> {
                friendship.setFriendshipStatus(FriendshipStatus.ACCEPTED);
                friendship = friendshipRepository.save(friendship);

                // Send the notification to the original requester
                String requesterId = friendship.getRequester().getId();
                Map<String, Object> tokenMap =
                        Map.of("requesterId", requesterId, "addresseeDisplayName", principal.displayName());

                notificationService.createNotification(CreateNotificationRequest.builder()
                        .template(NotificationTemplate.ACCEPTED_FRIEND_REQUEST)
                        .recipientId(requesterId)
                        .tokenMap(tokenMap)
                        .build());
                return friendship;
            }
            case BLOCKED ->
                throw new IllegalStateException(
                        "User " + friendship.getAddressee().getId() + " is blocked");
            default -> {
                return friendship;
            }
        }
    }

    @Override
    @Transactional
    public Friendship acceptFriendRequest(String requesterId, PlaygroundPrincipal principal) {
        Friendship updatedFriendship = null;

        Optional<Friendship> friendshipOptional =
                friendshipRepository.findByRequesterIdAndAddresseeId(requesterId, principal.id());
        if (friendshipOptional.isEmpty()) {
            throw new ResourceNotFoundException("friend_request", "requester", requesterId);
        }

        Friendship existingFriendship = friendshipOptional.get();

        switch (existingFriendship.getFriendshipStatus()) {
            case ACCEPTED -> updatedFriendship = existingFriendship;
            case PENDING -> {
                existingFriendship.setFriendshipStatus(FriendshipStatus.ACCEPTED);
                updatedFriendship = friendshipRepository.save(existingFriendship);

                // Send the notification to the original requester
                Map<String, Object> tokenMap =
                        Map.of("requesterId", requesterId, "addresseeDisplayName", principal.displayName());

                notificationService.createNotification(CreateNotificationRequest.builder()
                        .template(NotificationTemplate.ACCEPTED_FRIEND_REQUEST)
                        .recipientId(requesterId)
                        .tokenMap(tokenMap)
                        .build());
            }
            case DECLINED ->
                throw new IllegalStateException(
                        "User " + existingFriendship.getAddressee().getId() + " has been declined");
            case BLOCKED ->
                throw new IllegalStateException(
                        "User " + existingFriendship.getAddressee().getId() + " is blocked");
        }

        return updatedFriendship;
    }

    @Override
    @Transactional
    public Friendship declineFriendRequest(String requesterId, PlaygroundPrincipal principal) {
        Friendship updatedFriendship = null;

        Optional<Friendship> friendshipOptional =
                friendshipRepository.findByRequesterIdAndAddresseeId(requesterId, principal.id());
        if (friendshipOptional.isEmpty()) {
            throw new ResourceNotFoundException("friend_request", "requester", requesterId);
        }

        Friendship existingFriendship = friendshipOptional.get();

        switch (existingFriendship.getFriendshipStatus()) {
            case ACCEPTED -> throw new IllegalStateException("Cannot delince an accepted friend request");
            case PENDING -> {
                existingFriendship.setFriendshipStatus(FriendshipStatus.DECLINED);
                return friendshipRepository.save(existingFriendship);
            }
            case DECLINED -> {
                return existingFriendship;
            }
            case BLOCKED ->
                throw new IllegalStateException(
                        "User " + existingFriendship.getAddressee().getId() + " is blocked");
        }

        return updatedFriendship;
    }

    @Override
    @Transactional
    public Optional<Friendship> unfriend(String addresseeId, PlaygroundPrincipal principal) {
        Optional<Friendship> friendshipOptional =
                friendshipRepository.findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(
                        principal.id(), addresseeId, addresseeId, principal.id());
        friendshipOptional.ifPresent(friendshipRepository::delete);
        return friendshipOptional;
    }

    @Override
    @Transactional(readOnly = true)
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

    @Override
    @Transactional
    public Friendship blockFriend(String addresseeId, PlaygroundPrincipal principal) {
        Optional<Friendship> friendshipRequestedByPrincipal =
                friendshipRepository.findByRequesterIdAndAddresseeId(principal.id(), addresseeId);

        if (friendshipRequestedByPrincipal.isPresent()) {
            friendshipRequestedByPrincipal.get().setFriendshipStatus(FriendshipStatus.BLOCKED);
            return friendshipRepository.save(friendshipRequestedByPrincipal.get());
        }

        Optional<Friendship> friendshipAddressedToPrincipal =
                friendshipRepository.findByRequesterIdAndAddresseeId(addresseeId, principal.id());
        if (friendshipAddressedToPrincipal.isPresent()) {
            return blockFriendshipAddressedToPrincipal(friendshipAddressedToPrincipal.get(), principal);
        }

        return createBlockedFriendship(addresseeId, principal);
    }

    private Friendship blockFriendshipAddressedToPrincipal(Friendship friendship, PlaygroundPrincipal principal) {
        if (Objects.requireNonNull(friendship.getFriendshipStatus()) == FriendshipStatus.BLOCKED) {
            return friendship; // can't block someone who already blocked you
        }
        return createAndSaveFriendship(
                principal.id(), friendship.getRequester().getId(), FriendshipStatus.BLOCKED, friendship);
    }

    private Friendship createBlockedFriendship(String addresseeId, PlaygroundPrincipal principal) {
        Friendship friendship = new Friendship();
        friendship.setRequester(playgroundUserService.getUserStrict(principal.id()));
        friendship.setAddressee(playgroundUserService.getUserStrict(addresseeId));
        friendship.setFriendshipStatus(FriendshipStatus.BLOCKED);
        return createAndSaveFriendship(principal.id(), addresseeId, FriendshipStatus.BLOCKED, new Friendship());
    }

    private Friendship createAndSaveFriendship(
            String requesterId, String addresseeId, FriendshipStatus status, Friendship friendship) {
        friendship.setRequester(playgroundUserService.getUserStrict(requesterId));
        friendship.setAddressee(playgroundUserService.getUserStrict(addresseeId));
        friendship.setFriendshipStatus(status);
        return friendshipRepository.save(friendship);
    }
}
