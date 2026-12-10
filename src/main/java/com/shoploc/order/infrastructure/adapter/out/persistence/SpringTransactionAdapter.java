package com.shoploc.order.infrastructure.adapter.out.persistence;

import com.shoploc.order.application.port.out.TransactionPort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Outbound adapter: runs the work in a Spring transaction; any exception rolls everything back. */
@Component
class SpringTransactionAdapter implements TransactionPort {

    private final TransactionTemplate transactionTemplate;

    SpringTransactionAdapter(PlatformTransactionManager transactionManager) {
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public void inTransaction(Runnable work) {
        transactionTemplate.executeWithoutResult(status -> work.run());
    }
}
