package main

import (
	"context"
	"database/sql"
	"fmt"
	"log"
	"net/http"
	"os"

	_ "github.com/jackc/pgx/v5/stdlib"
	"github.com/labstack/echo/v5"
)

var Db *sql.DB

func main() {
	Cfg = loadConfig()
	if len(os.Args) > 1 && os.Args[1] == "-healthcheck" {
		os.Exit(runHealthcheck(Cfg.Port))
	}
	if err := Cfg.validate(); err != nil {
		log.Fatal("configuration: ", err)
	}
	switch Cfg.AuthMode {
	case "entra":
		entra = newEntraValidator(Cfg.EntraTenantID, Cfg.EntraAudiences, Cfg.EntraRequiredScope, Cfg.EntraCIAMDomain)
	case "dev":
		log.Println("WARNING: AUTH_MODE=dev trusts the X-Dev-User header. Local development only; use AUTH_MODE=entra on any reachable server.")
	}

	// Assign the package-level Db (":=" here would shadow it and leave Db nil in the handlers).
	var err error
	Db, err = sql.Open("pgx", Cfg.DatabaseURL)
	if err != nil {
		log.Fatal(err)
	}
	defer Db.Close()

	if err := Db.PingContext(context.Background()); err != nil {
		log.Fatal("Couldn't connect database: ", err)
	}

	fmt.Println("Successfully connected to PostgreSQL!")
	e := newServer()
	pusher = newFCMFromEnv() // nil unless FCM_PROJECT_ID + FCM_CREDENTIALS_FILE are set
	jobs, stopJobs := context.WithCancel(context.Background())
	defer stopJobs()
	startJobs(jobs)

	if err := e.Start(":" + Cfg.Port); err != nil {
		e.Logger.Error("failed to start server", "error", err)
	}
}

// newServer wires Juan's original routes and the app API under /api.
func newServer() *echo.Echo {
	e := echo.New()
	installGlobalMiddleware(e)

	// Route => handler
	e.GET("/", func(c *echo.Context) error {
		return c.String(http.StatusOK, "Hello, World!\n")
	})
	// Juan's original endpoints (handlers kept as they are). Part 14: signed-in users with a known role
	// only; listing emails, looking up user ids and creating users are for managers.
	legacy := e.Group("", authMiddleware(), requireKnownRole())
	legacy.POST("/emails", emailsHandler, requireManager())
	legacy.POST("/areas", areasHandler)
	legacy.POST("/products", productsHandler)
	legacy.POST("/spots", keysHandler)
	legacy.POST("/availableSpots", availableSpotsHandler)
	legacy.POST("/userId", userIdHandler, requireManager())
	legacy.POST("/newUser", createUserHandler, requireManager())

	registerAPI(e)
	return e
}
