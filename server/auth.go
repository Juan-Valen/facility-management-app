package main

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"net/mail"
	"strings"

	"github.com/labstack/echo/v5"
)

const (
	RoleManager    = "Manager"
	RoleSupervisor = "Supervisor"
	RoleWorker     = "Worker"   // a cleaner
	RolePending    = "Pending"  // signed in with Entra but not yet approved by a manager: no access
	RoleInactive   = "Inactive" // deactivated by a manager (offboarding): no access, history kept
)

// AuthUser is the signed-in user, stored on the request by authMiddleware.
type AuthUser struct {
	ID    int
	Email string
	Name  string
	Role  string
}

func (u *AuthUser) IsManager() bool { return u != nil && u.Role == RoleManager }

const userKey = "weclean.user"

func currentUser(c *echo.Context) *AuthUser {
	if u, ok := c.Get(userKey).(*AuthUser); ok {
		return u
	}
	return nil
}

// Identity is what the token (or the dev header) says about the caller.
type Identity struct {
	OID   string
	Email string
	Name  string
}

// authMiddleware finds the caller and loads (or creates) their users row.
func authMiddleware() echo.MiddlewareFunc {
	return func(next echo.HandlerFunc) echo.HandlerFunc {
		return func(c *echo.Context) error {
			id, err := identify(c)
			if err != nil {
				// The reason goes to the log (never the token); the client gets one generic message.
				slog.Info("unauthenticated request", "path", c.Request().URL.Path, "reason", err.Error())
				return httpErr(http.StatusUnauthorized, "sign in required")
			}
			ctx, cancel := dbCtx(c)
			defer cancel()
			u, err := resolveUser(ctx, id)
			if err != nil {
				return internalError(c, err)
			}
			c.Set(userKey, u)
			return next(c)
		}
	}
}

func identify(c *echo.Context) (Identity, error) {
	switch Cfg.AuthMode {
	case "dev":
		email := strings.TrimSpace(c.Request().Header.Get("X-Dev-User"))
		if _, err := mail.ParseAddress(email); err != nil {
			email = Cfg.DevUserEmail
		}
		return Identity{Email: strings.ToLower(email)}, nil
	case "entra":
		if entra == nil {
			return Identity{}, errors.New("entra validator not set up")
		}
		token := bearerToken(c.Request())
		if token == "" {
			return Identity{}, errors.New("missing bearer token")
		}
		id, err := entra.Validate(c.Request().Context(), token)
		if err != nil {
			return Identity{}, fmt.Errorf("%w: %v", errInvalidToken, err)
		}
		if _, err := mail.ParseAddress(id.Email); err != nil {
			return Identity{}, errors.New("the token has no usable email")
		}
		return id, nil
	default:
		return Identity{}, errors.New("authentication is not configured")
	}
}

// resolveUser maps an identity to a users row: by Entra object id, then by email; new people are added.
func resolveUser(ctx context.Context, id Identity) (*AuthUser, error) {
	u := &AuthUser{}
	row := Db.QueryRowContext(ctx, `
		SELECT user_id, email, name, role FROM users
		WHERE ($1 <> '' AND entra_oid::text = $1) OR lower(email) = lower($2)
		ORDER BY (entra_oid::text = $1) DESC NULLS LAST LIMIT 1`, id.OID, id.Email)
	err := row.Scan(&u.ID, &u.Email, &u.Name, &u.Role)
	if errors.Is(err, sql.ErrNoRows) {
		if id.Email == "" {
			return nil, errors.New("the token has no email")
		}
		name := id.Name
		if name == "" {
			name = nameFromEmail(id.Email)
		}
		// Self-service sign-up is open in the tenant, so a new account gets nothing until a manager sets a role.
		role := RolePending
		if Cfg.AuthMode == "dev" {
			role = Cfg.DevDefaultRole
		}
		err = Db.QueryRowContext(ctx, `
			INSERT INTO users (email, name, role, entra_oid) VALUES ($1, $2, $3, NULLIF($4, '')::uuid)
			ON CONFLICT (email) DO UPDATE SET email = EXCLUDED.email
			RETURNING user_id, email, name, role`, id.Email, name, role, id.OID).Scan(&u.ID, &u.Email, &u.Name, &u.Role)
		return u, err
	}
	if err != nil {
		return nil, err
	}
	if id.OID != "" {
		// Link the Entra account the first time it signs in.
		_, err = Db.ExecContext(ctx, `UPDATE users SET entra_oid = $1::uuid WHERE user_id = $2 AND entra_oid IS NULL`, id.OID, u.ID)
	}
	return u, err
}

func nameFromEmail(email string) string {
	local, _, _ := strings.Cut(email, "@")
	parts := strings.FieldsFunc(local, func(r rune) bool { return r == '.' || r == '_' || r == '-' })
	for i, p := range parts {
		if p != "" {
			parts[i] = strings.ToUpper(p[:1]) + p[1:]
		}
	}
	if len(parts) == 0 {
		return email
	}
	return strings.Join(parts, " ")
}
