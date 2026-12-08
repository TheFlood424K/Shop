package com.theflood424k.shoprevanced.util;

import java.util.Objects;
import java.util.UUID;

/**
 * Filter criteria for looking up a player's past shop transactions.
 * All fields are optional; null or default values mean "no constraint".
 */
public class TransactionLookupFilter {

    private final UUID ownerUUID;
    private final long startTime;
    private final long endTime;
    private final String customerName;
    private final ShopActionType actionType;
    private final int limit;

    /**
     * Creates an immutable filter from a fully populated builder.
     *
     * @param builder builder whose constraint values are copied
     */
    private TransactionLookupFilter(Builder builder) {
        this.ownerUUID = builder.ownerUUID;
        this.startTime = builder.startTime;
        this.endTime = builder.endTime;
        this.customerName = builder.customerName;
        this.actionType = builder.actionType;
        this.limit = builder.limit;
    }

    /**
     * Returns the shop owner the lookup is constrained to.
     *
     * @return owning player UUID, or {@code null} when no owner constraint is set
     */
    public UUID getOwnerUUID() {
        return ownerUUID;
    }

    /**
     * Returns the earliest transaction timestamp the lookup accepts.
     *
     * @return start of the lookup window in epoch milliseconds, or {@code 0} when unconstrained
     */
    public long getStartTime() {
        return startTime;
    }

    /**
     * Returns the latest transaction timestamp the lookup accepts.
     *
     * @return end of the lookup window in epoch milliseconds, or {@code 0} when unconstrained
     */
    public long getEndTime() {
        return endTime;
    }

    /**
     * Returns the customer name the lookup is constrained to.
     *
     * @return customer name to match, or {@code null} when unconstrained
     */
    public String getCustomerName() {
        return customerName;
    }

    /**
     * Returns the shop action the lookup is constrained to.
     *
     * @return action type to match, or {@code null} when unconstrained
     */
    public ShopActionType getActionType() {
        return actionType;
    }

    /**
     * Returns the cap on how many transactions the lookup may return.
     *
     * @return maximum result count, or {@code 0} when no limit is set
     */
    public int getLimit() {
        return limit;
    }

    /**
     * Compares every filter field for equality.
     *
     * @param o object to compare against
     * @return {@code true} when {@code o} is a {@code TransactionLookupFilter}
     *         with identical constraints
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        TransactionLookupFilter that = (TransactionLookupFilter) o;
        return startTime == that.startTime && endTime == that.endTime && limit == that.limit
                && Objects.equals(ownerUUID, that.ownerUUID)
                && Objects.equals(customerName, that.customerName)
                && actionType == that.actionType;
    }

    @Override
    /**
     * Hashes all filter fields consistently with {@link #equals(Object)}.
     *
     * @return hash code derived from every constraint field
     */
    public int hashCode() {
        return Objects.hash(ownerUUID, startTime, endTime, customerName, actionType, limit);
    }

    @Override
    /**
     * Renders every constraint field for logging and debugging.
     *
     * @return string form listing each filter field and value
     */
    public String toString() {
        return "TransactionLookupFilter{" +
                "ownerUUID=" + ownerUUID +
                ", startTime=" + startTime +
                ", endTime=" + endTime +
                ", customerName='" + customerName + '\'' +
                ", actionType=" + actionType +
                ", limit=" + limit +
                '}';
    }

    /**
     * Creates a new filter builder.
     *
     * @return a builder with every field left at its "no constraint" default
     */
    public static Builder builder() {
        /** Fresh builder; every field starts unset. */
        return new Builder();
    }

    /**
     * Fluent builder for {@link TransactionLookupFilter}; unset fields leave the
     * corresponding lookup constraint off.
     */
    public static class Builder {
        private UUID ownerUUID;
        private long startTime;
        private long endTime;
        private String customerName;
        private ShopActionType actionType;
        private int limit;

        /** Obtain instances through {@link TransactionLookupFilter#builder()}. */
        private Builder() {
        }

        /**
         * Constrains the lookup to shops owned by the given player.
         *
         * @param ownerUUID owning player UUID to match
         * @return this builder
         */
        public Builder ownerUUID(UUID ownerUUID) {
            this.ownerUUID = ownerUUID;
            return this;
        }

        /**
         * Sets the earliest timestamp the lookup accepts.
         *
         * @param startTime start of the lookup window in epoch milliseconds
         * @return this builder
         */
        public Builder startTime(long startTime) {
            this.startTime = startTime;
            return this;
        }

        /**
         * Sets the latest timestamp the lookup accepts.
         *
         * @param endTime end of the lookup window in epoch milliseconds
         * @return this builder
         */
        public Builder endTime(long endTime) {
            this.endTime = endTime;
            return this;
        }

        /**
         * Constrains the lookup to transactions by the given customer name.
         *
         * @param customerName customer name to match
         * @return this builder
         */
        public Builder customerName(String customerName) {
            this.customerName = customerName;
            return this;
        }

        /**
         * Constrains the lookup to one shop action type.
         *
         * @param actionType action type to match
         * @return this builder
         */
        public Builder actionType(ShopActionType actionType) {
            this.actionType = actionType;
            return this;
        }

        /**
         * Caps how many transactions the lookup may return.
         *
         * @param limit maximum result count
         * @return this builder
         */
        public Builder limit(int limit) {
            this.limit = limit;
            return this;
        }

        /**
         * Creates the immutable filter from the values set so far.
         *
         * @return a new {@link TransactionLookupFilter}
         */
        public TransactionLookupFilter build() {
            /** Snapshot of this builder's values. */
            return new TransactionLookupFilter(this);
        }
    }
}
