package sk.upjs.ics.metrix.security;

public enum Auth {
    INSTANCE;

    private volatile Principal principal;

    public Principal getPrincipal() {
        return principal;
    }

    public void setPrincipal(Principal principal) {
        this.principal = principal;
    }

    public boolean isAuthenticated() {
        return principal != null;
    }

    public void logout() {
        this.principal = null;
    }
}