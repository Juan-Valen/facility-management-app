package main

import (
	"errors"
	"fmt"
	"os"
	"regexp"
	"strconv"
	"strings"
)

// Config comes from environment variables, so no secrets live in the code.
type Config struct {
	DatabaseURL string
	Port        string
	// AuthMode: "dev" trusts the X-Dev-User header (local development only),
	// "entra" validates Microsoft Entra (MSAL) access tokens.
	AuthMode string
	// DevUserEmail is used in dev mode when a request has no X-Dev-User header.
	DevUserEmail string
	// DevDefaultRole is the role given to users that dev mode creates on first sight.
	DevDefaultRole string

	// Entra (AUTH_MODE=entra, part 14): tenant id, accepted token audiences (the API's client id and/or
	// "api://..." App ID URI) and, optionally, the delegated scope the token must carry.
	EntraTenantID      string
	EntraAudiences     []string
	EntraRequiredScope string
	// EntraCIAMDomain: for an Entra External ID tenant, the ciamlogin.com subdomain (e.g. "sivus"), so the
	// signing keys are read from <domain>.ciamlogin.com. Empty for a workforce tenant.
	EntraCIAMDomain string

	// CORSOrigins are the web origins allowed to call the API from a browser. Empty: none (the mobile
	// apps don't need CORS).
	CORSOrigins []string
	// RateLimitRPS / RateLimitBurst: requests per second per client IP; 0 turns the limit off.
	RateLimitRPS   float64
	RateLimitBurst int
	// TrustProxy: take the client IP from X-Forwarded-For (only behind your own reverse proxy).
	TrustProxy bool
}

var ciamDomainPattern = regexp.MustCompile(`^[a-z0-9-]{1,63}$`)

// Cfg is set in main (and in tests).
var Cfg = defaultConfig()

func defaultConfig() Config {
	return Config{
		DatabaseURL:    "postgres://localhost:5432/facility_management?sslmode=disable",
		Port:           "8080",
		AuthMode:       "dev",
		DevUserEmail:   "john.doe@example.com",
		DevDefaultRole: "Manager",
		RateLimitRPS:   20,
		RateLimitBurst: 60,
	}
}

func loadConfig() Config {
	c := defaultConfig()
	c.DatabaseURL = env("DATABASE_URL", c.DatabaseURL)
	c.Port = env("PORT", c.Port)
	c.AuthMode = strings.ToLower(env("AUTH_MODE", c.AuthMode))
	c.DevUserEmail = env("DEV_USER_EMAIL", c.DevUserEmail)
	c.DevDefaultRole = env("DEV_DEFAULT_ROLE", c.DevDefaultRole)
	c.EntraTenantID = env("ENTRA_TENANT_ID", "")
	c.EntraAudiences = list(env("ENTRA_AUDIENCE", ""))
	c.EntraRequiredScope = env("ENTRA_REQUIRED_SCOPE", "")
	c.EntraCIAMDomain = strings.TrimSuffix(env("ENTRA_CIAM_DOMAIN", ""), ".ciamlogin.com")
	c.CORSOrigins = list(env("CORS_ALLOWED_ORIGINS", ""))
	if v, err := strconv.ParseFloat(env("RATE_LIMIT_RPS", ""), 64); err == nil && v >= 0 {
		c.RateLimitRPS = v
	}
	if v, err := strconv.Atoi(env("RATE_LIMIT_BURST", "")); err == nil && v > 0 {
		c.RateLimitBurst = v
	}
	c.TrustProxy = env("TRUST_PROXY", "") == "true"
	return c
}

// validate refuses settings that would leave the server open, so a misconfigured deploy fails at start.
func (c Config) validate() error {
	switch c.AuthMode {
	case "dev":
	case "entra":
		if !uuidPattern.MatchString(c.EntraTenantID) {
			return errors.New("AUTH_MODE=entra needs ENTRA_TENANT_ID (the directory/tenant GUID)")
		}
		if c.EntraCIAMDomain != "" && !ciamDomainPattern.MatchString(c.EntraCIAMDomain) {
			return errors.New("ENTRA_CIAM_DOMAIN must be just the subdomain, e.g. sivus")
		}
		if len(c.EntraAudiences) == 0 {
			return errors.New("AUTH_MODE=entra needs ENTRA_AUDIENCE (the API's client id or api:// URI)")
		}
	default:
		return fmt.Errorf("unknown AUTH_MODE %q (use dev or entra)", c.AuthMode)
	}
	for _, o := range c.CORSOrigins {
		if o == "*" || !(strings.HasPrefix(o, "https://") || strings.HasPrefix(o, "http://localhost")) {
			return fmt.Errorf("CORS_ALLOWED_ORIGINS: %q is not allowed (list exact https:// origins)", o)
		}
	}
	return nil
}

func list(raw string) []string {
	var out []string
	for _, p := range strings.Split(raw, ",") {
		if p = strings.TrimSpace(p); p != "" {
			out = append(out, p)
		}
	}
	return out
}

func env(key, fallback string) string {
	if v := strings.TrimSpace(os.Getenv(key)); v != "" {
		return v
	}
	return fallback
}
