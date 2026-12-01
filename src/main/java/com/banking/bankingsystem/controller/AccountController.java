package com.banking.bankingsystem.controller;

import com.banking.bankingsystem.dto.AccountRequest;
import com.banking.bankingsystem.dto.AccountResponse;
import com.banking.bankingsystem.dto.AccountStatusUpdateRequest;
import com.banking.bankingsystem.dto.TransactionResponse;
import com.banking.bankingsystem.dto.TransferRequest;
import com.banking.bankingsystem.exception.AccountNotFoundException;
import com.banking.bankingsystem.service.AccountService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping
    public ResponseEntity<AccountResponse> createAccount(@Valid @RequestBody AccountRequest request) {
        AccountResponse response = accountService.createAccount(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public List<AccountResponse> getAllAccounts() {
        return accountService.getAllAccounts();
    }

    @GetMapping("/{accountNumber}")
    public ResponseEntity<AccountResponse> getAccountByNumber(@PathVariable String accountNumber) {
        return accountService.getAccountByNumber(accountNumber)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/{accountNumber}/balance")
    public ResponseEntity<Map<String, Object>> getAccountBalance(@PathVariable String accountNumber) {
        AccountResponse account = accountService.getAccountByNumber(accountNumber)
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + accountNumber));
        return ResponseEntity.ok(Map.of(
                "accountNumber", account.getAccountNumber(),
                "balance", account.getBalance(),
                "status", account.getStatus()
        ));
    }

    @PatchMapping("/{accountNumber}/status")
    public ResponseEntity<AccountResponse> updateAccountStatus(
            @PathVariable String accountNumber,
            @Valid @RequestBody AccountStatusUpdateRequest request) {
        return ResponseEntity.ok(accountService.updateAccountStatus(accountNumber, request.getStatus()));
    }

    @PostMapping("/{accountNumber}/deposit")
    public ResponseEntity<AccountResponse> depositMoney(
            @PathVariable String accountNumber,
            @RequestBody Object requestBody) {
        ParsedAmountRequest parsed = parseAmountBody(requestBody);
        AccountResponse updatedAccount = accountService.depositMoney(
                parsed.transactionId(), accountNumber, parsed.amount());
        return ResponseEntity.ok(updatedAccount);
    }

    @PostMapping("/{accountNumber}/withdraw")
    public ResponseEntity<AccountResponse> withdrawMoney(
            @PathVariable String accountNumber,
            @RequestBody Object requestBody) {
        ParsedAmountRequest parsed = parseAmountBody(requestBody);
        AccountResponse updatedAccount = accountService.withdrawMoney(
                parsed.transactionId(), accountNumber, parsed.amount());
        return ResponseEntity.ok(updatedAccount);
    }

    @PostMapping("/transfer")
    public ResponseEntity<TransactionResponse> transferMoney(@Valid @RequestBody TransferRequest request) {
        return ResponseEntity.ok(accountService.transferMoney(request));
    }

    @GetMapping("/{accountNumber}/transactions")
    public List<TransactionResponse> getTransactionsByAccountNumber(@PathVariable String accountNumber) {
        return accountService.getTransactionsByAccountNumber(accountNumber);
    }

    private ParsedAmountRequest parseAmountBody(Object requestBody) {
        if (requestBody instanceof Number number) {
            return new ParsedAmountRequest(null, new BigDecimal(number.toString()));
        }
        if (requestBody instanceof Map<?, ?> map) {
            Object txnObj = map.get("transactionId");
            String txnId = txnObj != null ? txnObj.toString() : null;
            Object amtObj = map.get("amount");
            BigDecimal amount = amtObj != null ? new BigDecimal(amtObj.toString()) : null;
            return new ParsedAmountRequest(txnId, amount);
        }
        return new ParsedAmountRequest(null, null);
    }

    private record ParsedAmountRequest(String transactionId, BigDecimal amount) {
    }
}
