package com.shoploc.order.application.port.out;

/**
 * Output port: runs work in one database transaction (everything is saved, or nothing).
 * It keeps the use case free of Spring while still saving the orders and emptying the cart together.
 */
public interface TransactionPort {

    void inTransaction(Runnable work);
}
