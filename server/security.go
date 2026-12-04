package main

import (
	"strings"

	"github.com/labstack/echo/v5"
	"github.com/labstack/echo/v5/middleware"
)

// Request limits (part 14).
const (
	maxJSONBodyBytes = 1 << 20 // 1 MB: every JSON request
	// Photo uploads (chat images, task photo proof) are JPEGs up to 5 MB (maxImageBytes) plus slack for headers.
	maxImageBodyBytes = maxImageBytes + 64*1024
)

// installGlobalMiddleware runs before routing-specific middleware on every request:
// panic recovery, security headers, CORS (only for configured origins), per-IP rate limit, body size limits.
func installGlobalMiddleware(e *echo.Echo) {
	if Cfg.TrustProxy {
		e.IPExtractor = echo.ExtractIPFromXFFHeader()
	} else {
		e.IPExtractor = echo.ExtractIPDirect()
	}

	e.Use(middleware.Recover())
	e.Use(middleware.SecureWithConfig(middleware.SecureConfig{
		ContentTypeNosniff:    "nosniff",
		XFrameOptions:         "DENY",
		HSTSMaxAge:            31536000, // sent only over HTTPS (TLS or X-Forwarded-Proto: https)
		ContentSecurityPolicy: "default-src 'none'; frame-ancestors 'none'",
		ReferrerPolicy:        "no-referrer",
	}))

	// No origins configured: no CORS headers at all, so browsers can't read the API from other sites.
	if len(Cfg.CORSOrigins) > 0 {
		e.Use(middleware.CORSWithConfig(middleware.CORSConfig{
			AllowOrigins: Cfg.CORSOrigins,
			AllowMethods: []string{"GET", "POST", "PUT", "DELETE"},
			AllowHeaders: []string{"Authorization", "Content-Type", "Idempotency-Key"},
			MaxAge:       600,
		}))
	}

	if Cfg.RateLimitRPS > 0 {
		store := middleware.NewRateLimiterMemoryStoreWithConfig(middleware.RateLimiterMemoryStoreConfig{
			Rate:  Cfg.RateLimitRPS,
			Burst: Cfg.RateLimitBurst,
		})
		e.Use(middleware.RateLimiterWithConfig(middleware.RateLimiterConfig{
			Skipper: func(c *echo.Context) bool { return c.Request().URL.Path == "/api/health" },
			Store:   store,
			IdentifierExtractor: func(c *echo.Context) (string, error) {
				return c.RealIP(), nil
			},
		}))
	}

	e.Use(middleware.BodyLimitWithConfig(middleware.BodyLimitConfig{
		Skipper:    isImageUpload,
		LimitBytes: maxJSONBodyBytes,
	}))
	e.Use(middleware.BodyLimitWithConfig(middleware.BodyLimitConfig{
		Skipper:    func(c *echo.Context) bool { return !isImageUpload(c) },
		LimitBytes: maxImageBodyBytes,
	}))
}

// isImageUpload: the routes that take a JPEG body.
func isImageUpload(c *echo.Context) bool {
	r := c.Request()
	if r.Method != "POST" {
		return false
	}
	p := r.URL.Path
	return p == "/api/task-photos" || (strings.HasPrefix(p, "/api/chat/conversations/") && strings.HasSuffix(p, "/images"))
}
