package main

import (
	"os"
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
}

// Cfg is set in main (and in tests).
var Cfg = defaultConfig()

func defaultConfig() Config {
	return Config{
		DatabaseURL:    "postgres://localhost:5432/facility_management?sslmode=disable",
		Port:           "8080",
		AuthMode:       "dev",
		DevUserEmail:   "john.doe@example.com",
		DevDefaultRole: "Manager",
	}
}

func loadConfig() Config {
	c := defaultConfig()
	c.DatabaseURL = env("DATABASE_URL", c.DatabaseURL)
	c.Port = env("PORT", c.Port)
	c.AuthMode = strings.ToLower(env("AUTH_MODE", c.AuthMode))
	c.DevUserEmail = env("DEV_USER_EMAIL", c.DevUserEmail)
	c.DevDefaultRole = env("DEV_DEFAULT_ROLE", c.DevDefaultRole)
	return c
}

func env(key, fallback string) string {
	if v := strings.TrimSpace(os.Getenv(key)); v != "" {
		return v
	}
	return fallback
}
