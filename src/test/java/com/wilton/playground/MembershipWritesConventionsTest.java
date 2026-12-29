package com.wilton.playground;

import static com.wilton.playground.MainClasses.nameOf;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnitAccess;
import com.tngtech.archunit.core.domain.JavaConstructor;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Modifying;

@Tag("conventions")
class MembershipWritesConventionsTest {

    private static final String THE_WRITER = "MembershipServiceImpl";

    private static final Pattern WRITES_BY_NAME = Pattern.compile("(save|delete|remove|flush).*");

    @Test
    void onlyTheMembershipServiceWritesAMembership() {
        assertThat(MainClasses.ALL.stream()
                        .filter(type -> !nameOf(type).equals(THE_WRITER))
                        .filter(type -> !type.isEquivalentTo(Membership.class))
                        .flatMap(MainClasses::callsAndReferencesFrom)
                        .filter(MembershipWritesConventionsTest::writesAMembership)
                        .map(call -> nameOf(call.getOriginOwner()) + "."
                                + call.getOrigin().getName() + " calls " + nameOf(call.getTargetOwner()) + "."
                                + call.getName()))
                .as("These change who belongs to a league, a group or an organization without the lock on the"
                        + " community's row, so two last administrators could both leave. Call MembershipService,"
                        + " which takes the lock first, and add a method there if none does what you need")
                .isEmpty();
    }

    @Test
    void theWritesOfTheServiceAreFound() {
        assertThat(MainClasses.ALL.stream()
                        .filter(type -> nameOf(type).equals(THE_WRITER))
                        .flatMap(MainClasses::callsAndReferencesFrom)
                        .filter(MembershipWritesConventionsTest::writesAMembership)
                        .map(JavaCodeUnitAccess::getName))
                .as("The service writes this way, so these show that the search works")
                .contains("save", "setRole", "end", JavaConstructor.CONSTRUCTOR_NAME);
    }

    private static boolean writesAMembership(JavaCodeUnitAccess<?> call) {
        JavaClass owner = call.getTargetOwner();
        if (owner.isEquivalentTo(Membership.class)) {
            return call.getTarget().getRawReturnType().isEquivalentTo(void.class);
        }
        return owner.isEquivalentTo(MembershipRepository.class)
                && (WRITES_BY_NAME.matcher(call.getName()).matches()
                        || call.getTarget()
                                .resolveMember()
                                .filter(method -> method.isMetaAnnotatedWith(Modifying.class))
                                .isPresent());
    }
}
