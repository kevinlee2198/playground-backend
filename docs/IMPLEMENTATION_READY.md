# Profile Visibility: Implementation Ready ✅

**Status:** APPROVED - Ready to code
**Alignment:** Backend + Frontend + Team Lead ✅
**Risk Level:** LOW
**Effort:** 7 hours backend, 4 hours frontend

---

## What Needs to Be Done

### Backend (This Agent)

**Priority 1: searchUsers Filtering** (1-2 hours)
- File: `src/main/java/com/wilton/playground/user/service/impl/PlaygroundUserServiceImpl.java`
- Change: Filter out PRIVATE users that viewer doesn't follow
- Impact: Search results slightly smaller for some queries
- Tests: Search for PRIVATE user → see if follower, don't see if non-follower

**Priority 2: followers/following Visibility** (2 hours)
- Files: `src/main/java/com/wilton/playground/user/controller/FollowController.java`
- Change: Add visibility check in `followers()` and `following()` queries
- Return: Empty `FollowConnection` if PRIVATE and non-follower
- Tests: Query PRIVATE user's followers/following → empty if non-follower

**Priority 3: Activity Feed Filtering** (1 hour)
- File: `src/main/java/com/wilton/playground/core/service/FollowingActivityFeedService.java`
- Change: Filter games from PRIVATE users you don't follow
- Impact: Activity feed naturally filters
- Tests: Feed only shows games from public users or private users you follow

**Priority 4: Game Rosters** (2 hours)
- File: `src/main/java/com/wilton/playground/user/controller/UserController.java` (playerUser batch mapper)
- Change: Filter `Player.user` based on profile visibility + game visibility
- Return: null for PRIVATE participants you don't follow
- Tests: Game roster shows "Private User" for filtered participants

**Priority 5: Batch Mappers** (1-2 hours)
- File: `src/main/java/com/wilton/playground/user/controller/UserController.java`
- Methods: `user()` (HasUser), `follower()`, `following()` (in FollowController)
- Change: Apply ProfileVisibilityFilter after fetching users
- Tests: Each mapper respects visibility

**NEW FILE: ProfileVisibilityFilter Service** (START HERE)
```java
// src/main/java/com/wilton/playground/user/service/ProfileVisibilityFilter.java

@Service
public class ProfileVisibilityFilter {
    private final UserPreferencesService userPreferencesService;
    private final FollowRepository followRepository;

    /**
     * Check if principal can view targetUser's profile
     */
    public boolean canViewProfile(String targetUserId, PlaygroundPrincipal principal) {
        // Self can always view
        if (principal != null && principal.id().equals(targetUserId)) {
            return true;
        }

        UserPreferences prefs = userPreferencesService.getByUserId(targetUserId);

        // PUBLIC users always viewable
        if (prefs.getProfileVisibility() == ProfileVisibility.PUBLIC) {
            return true;
        }

        // PRIVATE users only viewable by followers
        if (principal == null) {
            return false; // Unauthenticated can't view PRIVATE
        }

        return followRepository.existsByFollowerIdAndFollowingId(
            principal.id(), targetUserId);
    }

    /**
     * Filter a collection to only viewable users
     */
    public List<PlaygroundUser> filterVisibleUsers(
            Collection<PlaygroundUser> users,
            PlaygroundPrincipal principal) {
        return users.stream()
            .filter(u -> canViewProfile(u.getId(), principal))
            .collect(Collectors.toList());
    }
}
```

---

## Implementation Checklist

### Backend Development
- [ ] Create ProfileVisibilityFilter service
- [ ] Add unit tests for ProfileVisibilityFilter
- [ ] Update searchUsers in PlaygroundUserServiceImpl
- [ ] Add tests for searchUsers filtering
- [ ] Update followers() query in FollowController
- [ ] Update following() query in FollowController
- [ ] Add tests for followers/following queries
- [ ] Update FollowingActivityFeedService
- [ ] Add tests for activity feed filtering
- [ ] Update Player.user batch mapper
- [ ] Add tests for game roster filtering
- [ ] Update all batch mappers in UserController
- [ ] Add integration tests
- [ ] Add @GraphQlTest tests
- [ ] Code review
- [ ] Deploy to staging
- [ ] Manual QA testing
- [ ] Deploy to production

### Frontend Development (Parallel)
- [ ] Update profile page to handle null fields
- [ ] Add "Private User" placeholder in game rosters
- [ ] Update followers/following modals to show empty state message
- [ ] Handle null user fields throughout
- [ ] Styling for privacy messages
- [ ] E2E tests for privacy scenarios
- [ ] Code review
- [ ] Deploy to staging
- [ ] Manual QA testing
- [ ] Deploy to production

---

## What Frontend Will Receive

### When searchUsers is updated:
```graphql
query {
  searchUsers(input: {query: "alice"}) {
    edges {
      node {
        id displayName username
        # Returns only:
        # - PUBLIC users
        # - PRIVATE users you follow
        # - Missing: PRIVATE users you don't follow
      }
    }
  }
}
```

### When followers/following are updated:
```graphql
query {
  followers(userId: "alice") {
    edges { }  # Empty if alice is PRIVATE and you don't follow
    pageInfo { hasNextPage: false }
  }
}
```

### When game rosters are updated:
```graphql
query {
  game(id: 123) {
    participants {
      player {
        user {  # null if participant is PRIVATE and you don't follow
          id displayName
        }
      }
    }
  }
}
```

### When activity feed is updated:
```graphql
query {
  followingActivityFeed(first: 10) {
    edges {
      node {
        # Only games from:
        # - PUBLIC users
        # - PRIVATE users you follow
      }
    }
  }
}
```

---

## Testing Quick Reference

### Unit Tests (ProfileVisibilityFilter)
```java
@Test void canViewProfile_returnsTrueForSelf()
@Test void canViewProfile_returnsTrueForPublicUser()
@Test void canViewProfile_returnsTrueForFollowedPrivateUser()
@Test void canViewProfile_returnsFalseForUnfollowedPrivateUser()
@Test void canViewProfile_returnsFalseForUnauthenticated()
@Test void filterVisibleUsers_keepsPublicUsers()
@Test void filterVisibleUsers_removesPrivateNonFollowed()
```

### Integration Tests
```java
@Test void searchUsers_excludesPrivateNonFollowed()
@Test void followers_returnsEmptyForPrivateNonFollowed()
@Test void following_returnsEmptyForPrivateNonFollowed()
@Test void activityFeed_excludesPrivateNonFollowedGames()
@Test void gameRoster_nullsPrivateNonFollowedParticipants()
```

### GraphQL Tests
```java
@Test void queryFollowers_PRIVATE_nonFollower_returnsEmpty()
@Test void queryFollowing_PRIVATE_nonFollower_returnsEmpty()
@Test void querySearchUsers_PRIVATE_nonFollower_notIncluded()
```

---

## Deployment Order

1. **Deploy Backend First** ✅
   - ProfileVisibilityFilter service
   - searchUsers filtering
   - followers/following queries
   - Activity feed filtering
   - Game roster filtering
   - Batch mappers
   - All tests passing

2. **Then Deploy Frontend** ✅
   - Profile page updates
   - Modal handling
   - Placeholder UI
   - All E2E tests passing

**Why this order?**
- Backend changes are backward compatible (just fewer/null values)
- Frontend already handles nulls and empty lists
- No breaking changes, can rollback if needed

---

## Success Criteria

✅ ProfileVisibilityFilter service created and tested
✅ searchUsers excludes PRIVATE non-followed users
✅ followers/following return empty for PRIVATE non-followed
✅ Activity feed filters correctly
✅ Game rosters show "Private User" for filtered participants
✅ All batch mappers respect visibility
✅ All tests passing (unit, integration, E2E)
✅ No GraphQL errors on visibility-filtered queries
✅ Frontend handles all null/empty responses gracefully
✅ Product team approves experience

---

## Important Reminders

### Don't Do
- ❌ Change GraphQL schema (same types, just different data)
- ❌ Add "privacy_violation" errors (return empty/null instead)
- ❌ Break existing queries (same types returned, just filtered)
- ❌ Forget tests (need unit + integration + @GraphQlTest)

### Do
- ✅ Return empty FollowConnection (not error)
- ✅ Return null for user fields (not error)
- ✅ Filter in service/controller layer
- ✅ Test each visibility scenario
- ✅ Verify null-handling in frontend first

---

## Questions Answered (During Audit)

**Q: Should PRIVATE users appear in search?**
A: YES. PRIVATE is "restricted access", not "invisible". Users need to be findable.

**Q: Should PRIVATE users be allowed in PUBLIC games?**
A: YES (Option A). They consent by joining. Profile hidden to non-followers.

**Q: Should followers/following be hidden?**
A: YES. Prevents discovery of social connections you don't have access to.

**Q: Should notifications show PRIVATE followers?**
A: YES. They initiated the action, so they accept visibility.

**Q: Should chat members be hidden?**
A: NO. Only visible to chat members (already scoped correctly).

---

## Files Reference

### Core Implementation
- `ProfileVisibilityFilter.java` (NEW)
- `FollowController.java` (MODIFY: followers, following)
- `UserController.java` (MODIFY: batch mappers)
- `PlaygroundUserServiceImpl.java` (MODIFY: searchUsers)
- `FollowingActivityFeedService.java` (MODIFY: activity feed)

### Tests
- `ProfileVisibilityFilterTest.java` (NEW)
- `FollowControllerGraphQlTest.java` (MODIFY)
- `UserControllerGraphQlTest.java` (MODIFY)
- `PlaygroundUserServiceImplTest.java` (MODIFY)

### Documentation
- `profile-visibility-audit.md` (REFERENCE)
- `profile-visibility-implementation-plan.md` (REFERENCE)
- `PROFILE_VISIBILITY_SUMMARY.md` (REFERENCE)

---

## Go/No-Go Decision

**STATUS: GO ✅**

- [x] Backend audit complete
- [x] Frontend audit complete
- [x] Full alignment achieved
- [x] Design decisions finalized
- [x] Priority order agreed
- [x] Effort estimated
- [x] Risk assessed (LOW)
- [x] Frontend ready for parallel work
- [x] No blockers

**Recommendation:** Start implementation immediately.

---

## Contact

- **Backend Lead:** Implement ProfileVisibilityFilter + filtering logic
- **Frontend Lead:** Update UI for privacy messaging
- **QA:** Test visibility scenarios against checklist
- **Product:** Monitor release for user feedback

**Timeline:** 2-3 days (7 hours backend + 4 hours frontend + testing)
