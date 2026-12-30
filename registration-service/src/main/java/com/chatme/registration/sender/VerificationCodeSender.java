package com.chatme.registration.sender;

import java.time.Duration;

import com.google.i18n.phonenumbers.Phonenumber;

/**
 * VerificationCodeSender reponsible for sending verification code to phone
 * number and later verifying code
 * <p>
 * VerificationCodeSender may generate their own code or may rely on external
 * service to manage verification code
 * Either way, senders generally need to preserve some state associated with a
 * registration session
 * (either the generated verification code or a reference to a session or object
 * managed by an external service).
 * To do so, senders return a {@link AttemptData} object containing any data
 * that needs to be preserved from the
 * {@link #sendVerificationCode(Phonenumber.PhoneNumber)} method; those data
 * will
 * be provided later to the {@link #checkVerificationCode(String, byte[])}
 * method when a client provides a
 * verification code in the context of the same registration session.
 */
public interface VerificationCodeSender {

    String getName();

    Duration getAttemptTtl();

    /**
     * Sends a verification code to the given phone number. This method returns an
     * opaque string to be stored as part of the registration session that triggered
     * this request to send a verification
     * code; later, the same string will be provided to the
     * {@link #checkVerificationCode(String, byte[])} method when
     * called in the context of the same registration session.
     * 
     * @param phoneNumber the phone number to which to send a verification code
     * @return attempt data to be provided to the
     *         {@link #checkVerificationCode(String, byte[])} method later
     * @throws SenderRejectedRequestException if the sender received, but
     *                                        affirmatively rejected, the request
     */
    AttemptData sendVerificationCode(
            Phonenumber.PhoneNumber phoneNumber)
            throws SenderRejectedRequestException;

    /**
     * Checks whether the verification code provided by a client matches the
     * verification code sent via an earlier call to
     * {@link #sendVerificationCode(Phonenumber.PhoneNumber)}.
     *
     * @param verificationCode the verification code provided by a client
     * @param senderData       the sender data returned by
     *                         {@link #sendVerificationCode( Phonenumber.PhoneNumber)}
     *                         earlier in this registration session
     *
     * @return {@code true} if the provided {@code verificationCode} matches the
     *         expected verification code associated
     *         with this session
     *
     * @throws SenderRejectedRequestException if the sender received, but
     *                                        affirmatively rejected, the request
     */
    boolean checkVerificationCode(String verificationCode, byte[] senderData) throws SenderRejectedRequestException;

}