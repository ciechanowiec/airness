package com.example.starter.identity;

/**
 * What the identity provider says about the person it signed in: the subject it names them with, how they
 * are named and reached, whether it verified their address, and the role of this application it grants.
 *
 * @param subject  the subject the provider names the person with, which no change of address changes
 * @param profile  how the person is named and reached
 * @param verified whether the provider verified that the address is theirs
 * @param role     what the person may do in this application
 */
public record Claimed(String subject, UserProfile profile, boolean verified, Role role) {
}
