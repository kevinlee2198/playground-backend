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
import com.wilton.playground.user.exception.InvalidFriendshipStateException;
import com.wilton.playground.user.exception.SelfActionException;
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
import org.springframework.security.access.AccessDeniedException;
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
        return friendshipRepository.findBy(
                spec,
                query -> query.sortBy(scrollable.sort())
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

        Friendship friendship = createAndSaveFriendship(
                principal.id(), addresseeId, FriendshipStatus.PENDING, new Friendship(), principal);
        Map<String, Object> tokenMap = Map.of("senderId", principal.id());

        notificationService.createNotification(
                CreateNotificationRequest.builder()
                        .template(NotificationTemplate.FRIEND_REQUEST_RECEIVED)
                        .recipientId(friendship.getAddressee().getId())
                        .tokenMap(tokenMap)
                        .build(),
                principal);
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

                Map<String, Object> tokenMap = Map.of("senderId", principal.id());

                notificationService.createNotification(
                        CreateNotificationRequest.builder()
                                .template(NotificationTemplate.FRIEND_REQUEST_RECEIVED)
                                .recipientId(friendship.getAddressee().getId())
                                .tokenMap(tokenMap)
                                .build(),
                        principal);
                return friendship;
            }
            case BLOCKED -> throw new InvalidFriendshipStateException(friendship.getFriendshipStatus());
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
                Map<String, Object> tokenMap = Map.of("accepterId", principal.id());

                notificationService.createNotification(
                        CreateNotificationRequest.builder()
                                .template(NotificationTemplate.FRIEND_REQUEST_ACCEPTED)
                                .recipientId(requesterId)
                                .tokenMap(tokenMap)
                                .build(),
                        principal);
                return friendship;
            }
            case BLOCKED -> throw new InvalidFriendshipStateException(friendship.getFriendshipStatus());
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

        if (!existingFriendship.getAddressee().getId().equals(principal.id())) {
            throw new AccessDeniedException("Only the addressee of a friend request can accept it");
        }

        switch (existingFriendship.getFriendshipStatus()) {
            case ACCEPTED -> updatedFriendship = existingFriendship;
            case PENDING -> {
                existingFriendship.setFriendshipStatus(FriendshipStatus.ACCEPTED);
                updatedFriendship = friendshipRepository.save(existingFriendship);

                // Send the notification to the original requester
                Map<String, Object> tokenMap = Map.of("accepterId", principal.id());

                notificationService.createNotification(
                        CreateNotificationRequest.builder()
                                .template(NotificationTemplate.FRIEND_REQUEST_ACCEPTED)
                                .recipientId(requesterId)
                                .tokenMap(tokenMap)
                                .build(),
                        principal);
            }
            case DECLINED -> throw new InvalidFriendshipStateException(existingFriendship.getFriendshipStatus());
            case BLOCKED -> throw new InvalidFriendshipStateException(existingFriendship.getFriendshipStatus());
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

        if (!existingFriendship.getAddressee().getId().equals(principal.id())) {
            throw new AccessDeniedException("Only the addressee of a friend request can decline it");
        }

        switch (existingFriendship.getFriendshipStatus()) {
            case ACCEPTED -> throw new InvalidFriendshipStateException(existingFriendship.getFriendshipStatus());
            case PENDING -> {
                existingFriendship.setFriendshipStatus(FriendshipStatus.DECLINED);
                return friendshipRepository.save(existingFriendship);
            }
            case DECLINED -> {
                return existingFriendship;
            }
            case BLOCKED -> throw new InvalidFriendshipStateException(existingFriendship.getFriendshipStatus());
        }

        return updatedFriendship;
    }

    @Override
    @Transactional
    public Optional<Friendship> unfriend(String addresseeId, PlaygroundPrincipal principal) {
        if (addresseeId.equals(principal.id())) {
            throw new SelfActionException("Cannot unfriend yourself");
        }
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
        return friendshipRepository
                .findByRequesterIdAndAddresseeIdInAndFriendshipStatusNotOrAddresseeIdAndRequesterIdInAndFriendshipStatusNot(
                        principal.id(),
                        userIds,
                        FriendshipStatus.BLOCKED,
                        principal.id(),
                        userIds,
                        FriendshipStatus.BLOCKED,
                        scrollable.position(),
                        scrollable.limit(),
                        scrollable.sort());
    }

    @Override
    @Transactional
    public Friendship blockUser(String userId, PlaygroundPrincipal principal) {
        if (userId.equals(principal.id())) {
            throw new SelfActionException("Cannot block yourself");
        }
        Optional<Friendship> friendshipRequestedByPrincipal =
                friendshipRepository.findByRequesterIdAndAddresseeId(principal.id(), userId);

        if (friendshipRequestedByPrincipal.isPresent()) {
            friendshipRequestedByPrincipal.get().setFriendshipStatus(FriendshipStatus.BLOCKED);
            return friendshipRepository.save(friendshipRequestedByPrincipal.get());
        }

        Optional<Friendship> friendshipAddressedToPrincipal =
                friendshipRepository.findByRequesterIdAndAddresseeId(userId, principal.id());
        if (friendshipAddressedToPrincipal.isPresent()) {
            return transferBlockToPrincipalPerspective(friendshipAddressedToPrincipal.get(), principal);
        }

        return createBlockedFriendship(userId, principal);
    }

    @Override
    @Transactional
    public Friendship cancelFriendRequest(String addresseeId, PlaygroundPrincipal principal) {
        Optional<Friendship> friendshipOptional =
                friendshipRepository.findByRequesterIdAndAddresseeId(principal.id(), addresseeId);
        if (friendshipOptional.isEmpty()) {
            throw new ResourceNotFoundException("friend_request", "addressee", addresseeId);
        }

        Friendship friendship = friendshipOptional.get();
        if (friendship.getFriendshipStatus() != FriendshipStatus.PENDING) {
            throw new InvalidFriendshipStateException(friendship.getFriendshipStatus());
        }

        friendshipRepository.delete(friendship);
        return friendship;
    }

    @Override
    @Transactional
    public Optional<Friendship> unblockUser(String blockedUserId, PlaygroundPrincipal principal) {
        Optional<Friendship> outgoingBlock = friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                principal.id(), blockedUserId, FriendshipStatus.BLOCKED);

        if (outgoingBlock.isPresent()) {
            Friendship friendship = outgoingBlock.get();
            friendshipRepository.delete(friendship);
            return Optional.of(friendship);
        }

        Optional<Friendship> incomingBlock = friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                blockedUserId, principal.id(), FriendshipStatus.BLOCKED);

        if (incomingBlock.isPresent()) {
            throw new AccessDeniedException("You cannot unblock a user who blocked you");
        }

        throw new ResourceNotFoundException("blocked_user", "userId", blockedUserId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isEitherUserBlocked(String userId1, String userId2) {
        return friendshipRepository
                .findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(userId1, userId2, userId2, userId1)
                .map(f -> f.getFriendshipStatus() == FriendshipStatus.BLOCKED)
                .orElse(false);
    }

    private Friendship transferBlockToPrincipalPerspective(Friendship friendship, PlaygroundPrincipal principal) {
        if (Objects.requireNonNull(friendship.getFriendshipStatus()) == FriendshipStatus.BLOCKED) {
            throw new AccessDeniedException("You cannot block a user who has blocked you");
        }
        return createAndSaveFriendship(
                principal.id(), friendship.getRequester().getId(), FriendshipStatus.BLOCKED, friendship, principal);
    }

    private Friendship createBlockedFriendship(String addresseeId, PlaygroundPrincipal principal) {
        return createAndSaveFriendship(
                principal.id(), addresseeId, FriendshipStatus.BLOCKED, new Friendship(), principal);
    }

    private Friendship createAndSaveFriendship(
            String requesterId,
            String addresseeId,
            FriendshipStatus status,
            Friendship friendship,
            PlaygroundPrincipal principal) {
        friendship.setRequester(playgroundUserService.getUserStrict(requesterId, principal));
        friendship.setAddressee(playgroundUserService.getUserStrict(addresseeId, principal));
        friendship.setFriendshipStatus(status);
        return friendshipRepository.save(friendship);
    }
}
