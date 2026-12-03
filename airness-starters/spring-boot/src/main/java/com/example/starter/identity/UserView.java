package com.example.starter.identity;

import com.example.starter.media.MediaView;
import java.time.LocalDateTime;
import org.jspecify.annotations.Nullable;

/**
 * What the list of the accounts shows about one of them.
 *
 * @param profile    how the account is named and reached
 * @param role       what the account may do, as the identity provider granted it at the last sign-in
 * @param portrait   the portrait the account is shown with, or {@link MediaView#NONE}
 * @param signedInAt when the account last signed in, in the zone the application keeps, or nothing where it
 *                   never has
 */
public record UserView(UserProfile profile, Role role, MediaView portrait, @Nullable LocalDateTime signedInAt) {
}
