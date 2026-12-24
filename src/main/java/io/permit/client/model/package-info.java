/**
 * What the Permit API takes and returns.
 *
 * <p>Every object is immutable. Build one for a request with its {@code builder}, which takes the
 * required values. In an update, a value that you do not set stays as it is, a setter changes it,
 * and {@code clear...} removes it. A setter does not take null, and an accessor that is marked
 * {@link org.jspecify.annotations.Nullable} returns null for a value that the reply does not have.
 *
 * <p>Attributes keep every digit: an integer is a {@link java.lang.Long}, or a {@link
 * java.math.BigInteger} if it does not fit, and other numbers are a {@link java.math.BigDecimal}.
 *
 * <p>A request that stores attributes, conditions or settings takes numbers from -2^63 to 2^64-1.
 * For a number outside this range the builder throws {@link java.lang.IllegalArgumentException},
 * before anything is sent. Send a larger number as text.
 *
 * <p>A type such as {@link io.permit.client.model.AttributeType} has constants for the values that
 * this version knows, and keeps a value that the API added later. Compare it with {@code equals}.
 *
 * <p>Early access: the API may change, and this client with it, also in a minor release. This
 * applies to the classes whose Javadoc says so.
 */
@NullMarked
package io.permit.client.model;

import org.jspecify.annotations.NullMarked;
