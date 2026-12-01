package com.banking.bankingsystem.repository;

import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.enums.AccountStatus;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    @EntityGraph(attributePaths = "customer")
    Optional<Account> findByAccountNumber(String accountNumber);

    @Override
    @EntityGraph(attributePaths = "customer")
    List<Account> findAll();

    /**
     * Acquires a PostgreSQL row-level exclusive lock (SELECT ... FOR UPDATE)
     * to serialize concurrent balance updates and prevent lost updates or negative balances.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints({@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000")})
    @Query("SELECT a FROM Account a WHERE a.accountNumber = :accountNumber")
    Optional<Account> findByAccountNumberForUpdate(@Param("accountNumber") String accountNumber);

    boolean existsByAccountNumber(String accountNumber);

    List<Account> findByCustomerId(Long customerId);

    List<Account> findByCustomerCustomerCode(String customerCode);

    List<Account> findByStatus(AccountStatus status);
}
