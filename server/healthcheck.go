package main

import (
	"fmt"
	"net/http"
	"time"
)

// runHealthcheck is "server -healthcheck": the Docker HEALTHCHECK (the image has no shell or curl).
// It asks the running server's /api/health, which also pings the database. Returns the process exit code.
func runHealthcheck(port string) int {
	client := &http.Client{Timeout: 3 * time.Second}
	resp, err := client.Get("http://127.0.0.1:" + port + "/api/health")
	if err != nil {
		fmt.Println("unhealthy:", err)
		return 1
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		fmt.Println("unhealthy: status", resp.StatusCode)
		return 1
	}
	return 0
}
