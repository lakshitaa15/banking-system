package com.banking.bankingsystem.service;

import com.banking.bankingsystem.dto.AccountRequest;
import com.banking.bankingsystem.dto.AccountResponse;
import com.banking.bankingsystem.dto.TransactionResponse;
import com.banking.bankingsystem.dto.TransferRequest;
import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.entity.Transaction;
import com.banking.bankingsystem.entity.enums.AccountStatus;
import com.banking.bankingsystem.entity.enums.AccountType;
import com.banking.bankingsystem.entity.enums.CustomerStatus;
import com.banking.bankingsystem.entity.enums.ErrorCategory;
import com.banking.bankingsystem.entity.enums.TransactionStatus;
import com.banking.bankingsystem.entity.enums.TransactionType;
import com.banking.bankingsystem.exception.AccountNotFoundException;
import com.banking.bankingsystem.exception.BankingException;
import com.banking.bankingsystem.exception.CustomerNotFoundException;
import com.banking.bankingsystem.exception.DuplicateTransactionException;
import com.banking.bankingsystem.exception.InsufficientBalanceException;
import com.banking.bankingsystem.exception.InvalidTransactionException;
import com.banking.bankingsystem.logging.StructuredTransactionLogger;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.CustomerRepository;
import com.banking.bankingsystem.repository.TransactionRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class AccountService {

    private final AccountRepository accountRepository;
    private final CustomerRepository customerRepository;
    private final TransactionRepository transactionRepository;
    private final TransactionExecutionService transactionExecutionService;
    private final TransactionAuditService transactionAuditService;
    private final StructuredTransactionLogger structuredLogger;

    public AccountService(AccountRepository accountRepository,
                          CustomerRepository customerRepository,
                          TransactionRepository transactionRepository,
                          TransactionExecutionService transactionExecutionService,
                          TransactionAuditService transactionAuditService,
                          StructuredTransactionLogger structuredLogger) {
        this.accountRepository = accountRepository;
        this.customerRepository = customerRepository;
        this.transactionRepository = transactionRepository;
        this.transactionExecutionService = transactionExecutionService;
        this.transactionAuditService = transactionAuditService;
        this.structuredLogger = structuredLogger;
    }

    @Transactional
    public AccountResponse createAccount(AccountRequest request) {
        if (accountRepository.existsByAccountNumber(request.getAccountNumber())) {
            throw new IllegalArgumentException("Account number already exists");
        }

        Customer customer = resolveOrCreateCustomer(request);

        Account account = new Account();
        account.setCustomer(customer);
        account.setAccountHolderName(request.getAccountHolderName());
        account.setAccountNumber(request.getAccountNumber());
        account.setAccountType(request.getAccountType() != null ? request.getAccountType() : AccountType.SAVINGS);
        account.setBalance(request.getBalance());
        account.setStatus(request.getStatus() != null ? request.getStatus() : AccountStatus.ACTIVE);

        Account savedAccount = accountRepository.save(account);
        return toAccountResponse(savedAccount);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> getAllAccounts() {
        return accountRepository.findAll()
                .stream()
                .map(this::toAccountResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<AccountResponse> getAccountByNumber(String accountNumber) {
        return accountRepository.findByAccountNumber(accountNumber)
                .map(this::toAccountResponse);
    }

    @Transactional
    public AccountResponse updateAccountStatus(String accountNumber, AccountStatus status) {
        Account account = accountRepository.findByAccountNumberForUpdate(accountNumber)
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + accountNumber));
        account.setStatus(status);
        Account updated = accountRepository.save(account);
        return toAccountResponse(updated);
    }

    public AccountResponse depositMoney(String accountNumber, BigDecimal amount) {
        return depositMoney(null, accountNumber, amount);
    }

    public AccountResponse depositMoney(String transactionId, String accountNumber, BigDecimal amount) {
        TransactionResponse response = executeWithAudit(
                transactionId, accountNumber, null, TransactionType.DEPOSIT, amount,
                (txnId, startNanos) -> transactionExecutionService.executeDeposit(txnId, accountNumber, amount, startNanos)
        );
        return accountRepository.findByAccountNumber(accountNumber)
                .map(this::toAccountResponse)
                .orElse(new AccountResponse(null, null, null, accountNumber, "SAVINGS", response.getBalanceAfter(), "ACTIVE"));
    }

    public TransactionResponse depositWithReceipt(String transactionId, String accountNumber, BigDecimal amount) {
        return executeWithAudit(
                transactionId, accountNumber, null, TransactionType.DEPOSIT, amount,
                (txnId, startNanos) -> transactionExecutionService.executeDeposit(txnId, accountNumber, amount, startNanos)
        );
    }

    public AccountResponse withdrawMoney(String accountNumber, BigDecimal amount) {
        return withdrawMoney(null, accountNumber, amount);
    }

    public AccountResponse withdrawMoney(String transactionId, String accountNumber, BigDecimal amount) {
        TransactionResponse response = executeWithAudit(
                transactionId, accountNumber, null, TransactionType.WITHDRAWAL, amount,
                (txnId, startNanos) -> transactionExecutionService.executeWithdrawal(txnId, accountNumber, amount, startNanos)
        );
        return accountRepository.findByAccountNumber(accountNumber)
                .map(this::toAccountResponse)
                .orElse(new AccountResponse(null, null, null, accountNumber, "SAVINGS", response.getBalanceAfter(), "ACTIVE"));
    }

    public TransactionResponse withdrawWithReceipt(String transactionId, String accountNumber, BigDecimal amount) {
        return executeWithAudit(
                transactionId, accountNumber, null, TransactionType.WITHDRAWAL, amount,
                (txnId, startNanos) -> transactionExecutionService.executeWithdrawal(txnId, accountNumber, amount, startNanos)
        );
    }

    public TransactionResponse transferMoney(TransferRequest request) {
        return executeWithAudit(
                request.getTransactionId(),
                request.getFromAccountNumber(),
                request.getToAccountNumber(),
                TransactionType.TRANSFER,
                request.getAmount(),
                (txnId, startNanos) -> transactionExecutionService.executeTransfer(
                        txnId, request.getFromAccountNumber(), request.getToAccountNumber(), request.getAmount(), startNanos)
        );
    }

    @Transactional(readOnly = true)
    public List<TransactionResponse> getTransactionsByAccountNumber(String accountNumber) {
        if (!accountRepository.existsByAccountNumber(accountNumber)) {
            throw new AccountNotFoundException("Account not found: " + accountNumber);
        }

        return transactionRepository
                .findByAccountNumberOrTargetAccountNumberOrderByTransactionDateDesc(accountNumber, accountNumber)
                .stream()
                .map(this::toTransactionResponse)
                .toList();
    }

    private TransactionResponse executeWithAudit(String rawTransactionId,
                                               String accountNumber,
                                               String targetAccountNumber,
                                               TransactionType operation,
                                               BigDecimal amount,
                                               TransactionExecutor executor) {
        String txnId = normalizeTransactionId(rawTransactionId);
        long startNanos = System.nanoTime();
        structuredLogger.logStarted(txnId, accountNumber, operation.name(), amount);

        try {
            TransactionResponse response = executor.execute(txnId, startNanos);
            long durationMs = elapsedMs(startNanos);
            structuredLogger.logSuccess(txnId, accountNumber, operation.name(), amount, durationMs);
            return response;
        } catch (DuplicateTransactionException ex) {
            long durationMs = elapsedMs(startNanos);
            transactionAuditService.recordDuplicateAttempt(
                    txnId, accountNumber, targetAccountNumber, operation.name(),
                    amount, ex.getMessage(), durationMs
            );
            structuredLogger.logRejected(txnId, accountNumber, operation.name(), amount,
                    durationMs, ErrorCategory.DUPLICATE_TRANSACTION, ex.getMessage());
            throw ex;
        } catch (InvalidTransactionException | AccountNotFoundException ex) {
            long durationMs = elapsedMs(startNanos);
            transactionAuditService.recordFailureOutcome(
                    txnId, accountNumber, targetAccountNumber, operation.name(),
                    amount, TransactionStatus.REJECTED, ex.getErrorCategory(), ex.getMessage(), durationMs
            );
            structuredLogger.logRejected(txnId, accountNumber, operation.name(), amount,
                    durationMs, ex.getErrorCategory(), ex.getMessage());
            throw ex;
        } catch (InsufficientBalanceException ex) {
            long durationMs = elapsedMs(startNanos);
            transactionAuditService.recordFailureOutcome(
                    txnId, accountNumber, targetAccountNumber, operation.name(),
                    amount, TransactionStatus.FAILED, ex.getErrorCategory(), ex.getMessage(), durationMs
            );
            structuredLogger.logFailed(txnId, accountNumber, operation.name(), amount,
                    durationMs, ex.getErrorCategory(), ex.getMessage());
            throw ex;
        } catch (DataIntegrityViolationException ex) {
            long durationMs = elapsedMs(startNanos);
            if (transactionRepository.existsByTransactionId(txnId)) {
                String msg = "Duplicate transaction ID rejected by database uniqueness constraint: " + txnId;
                transactionAuditService.recordDuplicateAttempt(
                        txnId, accountNumber, targetAccountNumber, operation.name(), amount, msg, durationMs
                );
                structuredLogger.logRejected(txnId, accountNumber, operation.name(), amount,
                        durationMs, ErrorCategory.DUPLICATE_TRANSACTION, msg);
                throw new DuplicateTransactionException(msg, txnId);
            }
            String msg = ex.getMostSpecificCause().getMessage();
            transactionAuditService.recordFailureOutcome(
                    txnId, accountNumber, targetAccountNumber, operation.name(),
                    amount, TransactionStatus.FAILED, ErrorCategory.CONCURRENCY_ERROR, msg, durationMs
            );
            structuredLogger.logFailed(txnId, accountNumber, operation.name(), amount,
                    durationMs, ErrorCategory.CONCURRENCY_ERROR, msg);
            throw ex;
        } catch (BankingException ex) {
            long durationMs = elapsedMs(startNanos);
            transactionAuditService.recordFailureOutcome(
                    txnId, accountNumber, targetAccountNumber, operation.name(),
                    amount, TransactionStatus.FAILED, ex.getErrorCategory(), ex.getMessage(), durationMs
            );
            structuredLogger.logFailed(txnId, accountNumber, operation.name(), amount,
                    durationMs, ex.getErrorCategory(), ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            long durationMs = elapsedMs(startNanos);
            transactionAuditService.recordFailureOutcome(
                    txnId, accountNumber, targetAccountNumber, operation.name(),
                    amount, TransactionStatus.FAILED, ErrorCategory.SYSTEM_ERROR, ex.getMessage(), durationMs
            );
            structuredLogger.logFailed(txnId, accountNumber, operation.name(), amount,
                    durationMs, ErrorCategory.SYSTEM_ERROR, ex.getMessage());
            throw ex;
        }
    }

    private Customer resolveOrCreateCustomer(AccountRequest request) {
        if (request.getCustomerId() != null) {
            return customerRepository.findById(request.getCustomerId())
                    .orElseThrow(() -> new CustomerNotFoundException(
                            "Customer not found with ID: " + request.getCustomerId()));
        }
        if (request.getCustomerCode() != null && !request.getCustomerCode().isBlank()) {
            return customerRepository.findByCustomerCode(request.getCustomerCode().trim())
                    .orElseThrow(() -> new CustomerNotFoundException(
                            "Customer not found with code: " + request.getCustomerCode()));
        }

        String defaultCode = "CUST-" + request.getAccountNumber();
        return customerRepository.findByCustomerCode(defaultCode).orElseGet(() -> {
            Customer customer = new Customer();
            customer.setCustomerCode(defaultCode);
            customer.setFullName(request.getAccountHolderName());
            customer.setEmail("customer." + request.getAccountNumber() + "@banking.local");
            customer.setPhone("+91-0000000000");
            customer.setStatus(CustomerStatus.ACTIVE);
            return customerRepository.save(customer);
        });
    }

    private String normalizeTransactionId(String transactionId) {
        return (transactionId != null && !transactionId.isBlank())
                ? transactionId.trim()
                : "TXN-" + UUID.randomUUID();
    }

    private long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private AccountResponse toAccountResponse(Account account) {
        return new AccountResponse(
                account.getId(),
                account.getCustomer() != null ? account.getCustomer().getCustomerCode() : null,
                account.getAccountHolderName(),
                account.getAccountNumber(),
                account.getAccountType() != null ? account.getAccountType().name() : AccountType.SAVINGS.name(),
                account.getBalance(),
                account.getStatus() != null ? account.getStatus().name() : AccountStatus.ACTIVE.name()
        );
    }

    private TransactionResponse toTransactionResponse(Transaction t) {
        return new TransactionResponse(
                t.getId(),
                t.getTransactionId(),
                t.getAccountNumber(),
                t.getTargetAccountNumber(),
                t.getTransactionType(),
                t.getAmount(),
                t.getStatus() != null ? t.getStatus().name() : TransactionStatus.SUCCESS.name(),
                t.getFailureReason(),
                t.getBalanceBefore(),
                t.getBalanceAfter(),
                t.getThreadName(),
                t.getDurationMs(),
                t.getTransactionDate()
        );
    }

    @FunctionalInterface
    private interface TransactionExecutor {
        TransactionResponse execute(String txnId, long startNanos);
    }
}
