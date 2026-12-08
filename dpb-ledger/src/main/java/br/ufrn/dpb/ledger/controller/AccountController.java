package br.ufrn.dpb.ledger.controller;

import br.ufrn.dpb.ledger.model.Account;
import br.ufrn.dpb.ledger.service.AccountService;
import br.ufrn.dpb.middleware.annotation.MethodMapping;
import br.ufrn.dpb.middleware.annotation.Param;
import br.ufrn.dpb.middleware.annotation.RemoteObject;
import br.ufrn.dpb.middleware.annotation.Static;

import java.util.List;

@RemoteObject(id = "accounts")
@Static
public class AccountController {
    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @MethodMapping(method = MethodMapping.HttpMethod.POST, path = "register")
    public Account.AccountView register(@Param(name = "email") String email, @Param(name = "passwordHash") String passwordHash,
                                        @Param(name = "tradingName") String tradingName, @Param(name = "cnpj") String cnpj) {
        return accounts.registerMerchant(email, passwordHash, tradingName, cnpj);
    }

    @MethodMapping(method = MethodMapping.HttpMethod.POST, path = "staff")
    public Account.AccountView staff(@Param(name = "email") String email, @Param(name = "passwordHash") String passwordHash,
                                     @Param(name = "role") Account.Role role) {
        return accounts.createStaff(email, passwordHash, role);
    }

    @MethodMapping(method = MethodMapping.HttpMethod.POST, path = "credentials")
    public Account credentials(@Param(name = "email") String email) {
        return accounts.credentials(email);
    }

    @MethodMapping(method = MethodMapping.HttpMethod.GET, path = "list")
    public List<Account.AccountView> list(@Param(name = "status") Account.Status status) {
        return accounts.list(status);
    }

    @MethodMapping(method = MethodMapping.HttpMethod.POST, path = "approve")
    public Account.AccountView approve(@Param(name = "id") String id) {
        return accounts.approve(id);
    }

    @MethodMapping(method = MethodMapping.HttpMethod.POST, path = "reject")
    public Account.AccountView reject(@Param(name = "id") String id, @Param(name = "reason") String reason) {
        return accounts.reject(id, reason);
    }
}
