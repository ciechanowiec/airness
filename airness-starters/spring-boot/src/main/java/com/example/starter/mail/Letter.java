package com.example.starter.mail;

/**
 * One email of plain text to one recipient. The sender is the application's own, which the settings name.
 *
 * @param to      the address it is sent to
 * @param subject what its subject line says
 * @param text    what it says
 */
public record Letter(String to, String subject, String text) {
}
