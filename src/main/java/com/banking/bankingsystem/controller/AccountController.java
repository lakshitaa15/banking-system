
package com.banking.bankingsystem.controller;
import java.math.BigDecimal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PathVariable;
import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.service.AccountService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    // Create a new account
    @PostMapping
    public ResponseEntity<Account> createAccount(
            @RequestBody Account account) {

        Account savedAccount =
                accountService.createAccount(account);

        return new ResponseEntity<>(
                savedAccount, HttpStatus.CREATED);
    }

    // Get all accounts
    @GetMapping
    public List<Account> getAllAccounts() {
        return accountService.getAllAccounts();
    }

    // Get account by account number
    @GetMapping("/{accountNumber}")
    public ResponseEntity<Account> getAccountByNumber(
            @PathVariable String accountNumber) {

        return accountService
                .getAccountByNumber(accountNumber)
                .map(ResponseEntity::ok)
                .orElseGet(() ->
                        ResponseEntity.notFound().build());
    }
    @PostMapping("/{accountNumber}/deposit")
    public ResponseEntity<Account> depositMoney(
            @PathVariable String accountNumber,
            @RequestBody java.util.Map<String, BigDecimal> request) {

        BigDecimal amount = request.get("amount");

        Account updatedAccount =
                accountService.depositMoney(accountNumber, amount);

        return ResponseEntity.ok(updatedAccount);
    }
}
