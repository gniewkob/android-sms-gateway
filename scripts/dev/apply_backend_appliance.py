#!/usr/bin/env python3
"""Apply a bounded appliance overlay to a clean, exact upstream checkout."""
import pathlib
import subprocess
import sys

PIN = "f07dbc74c353e87a7781203d8af74918aa6784c8"
NOTE = "// Modified for the appliance fork: local transport policy."

def main():
    root = pathlib.Path(sys.argv[1]).resolve(strict=True)
    def git(*args):
        return subprocess.check_output(["git", "-C", str(root), *args], text=True).strip()
    if git("rev-parse", "HEAD") != PIN or git("status", "--porcelain"):
        raise SystemExit("BLOCKED: exact clean source required")
    planned = {}
    def edit(path, replacements):
        p = root / path
        source = p.read_text()
        for old, new in replacements:
            if source.count(old) != 1:
                raise SystemExit("BLOCKED: unexpected source in " + path)
            source = source.replace(old, new)
        planned[p] = NOTE + "\n" + source
    edit("internal/config/module.go", [
        ('func(log *zap.Logger) Config {', 'func(log *zap.Logger) (Config, error) {'),
        ('log.Error("Error loading config", zap.Error(err))', 'return Config{}, fmt.Errorf("configuration load failed: %w", err)'),
        ('return defaultConfig', '''if defaultConfig.Gateway.Mode != GatewayModePrivate || len(defaultConfig.Gateway.PrivateToken) < 32 {
                    return Config{}, fmt.Errorf("private configuration required")
                }
                if err := ValidateApplianceListen(defaultConfig.HTTP.Listen); err != nil {
                    return Config{}, err
                }
                return defaultConfig, nil'''),
        ('func(cfg Config) db.Config {\n\t\t\treturn db.Config{', '''func(cfg Config) (db.Config, error) {
            dsn, err := ApplianceDSN(cfg.Database)
            if err != nil { return db.Config{}, err }
            return db.Config{'''),
        ('DSN:             "",', 'DSN:             dsn,'),
        ('ConnMaxLifetime: 0,\n\t\t\t}\n\t\t}),', 'ConnMaxLifetime: 0,\n\t\t\t}, nil\n\t\t}),'),
        ('mode = push.ModeUpstream', 'mode = push.ModeDisabled'),
    ])
    edit("internal/worker/config/module.go", [
        ('"fmt"', '"fmt"\n appconfig "github.com/android-sms-gateway/server/internal/config"'),
        ('return cfg, nil', 'if err := appconfig.ValidateApplianceListen(cfg.HTTP.Listen); err != nil { return Config{}, err }; return cfg, nil'),
        ('func(cfg Config) db.Config {\n\t\t\treturn db.Config{', '''func(cfg Config) (db.Config, error) {
            dsn, err := appconfig.ApplianceDSN(cfg.Database)
            if err != nil { return db.Config{}, err }
            return db.Config{'''),
        ('DSN:             "",', 'DSN:             dsn,'),
        ('MaxIdleConns:    cfg.Database.MaxIdleConns,\n\t\t\t}', 'MaxIdleConns:    cfg.Database.MaxIdleConns,\n\t\t\t}, nil'),
    ])
    edit("internal/sms-gateway/modules/push/types.go", [
        ('ModeUpstream Mode = "upstream"', 'ModeUpstream Mode = "upstream"\n ModeDisabled Mode = "disabled"'),
    ])
    edit("internal/sms-gateway/modules/push/client.go", [
        ('"errors"', '"errors"\n "context"'),
        ('switch config.Mode {', 'switch config.Mode {\n case ModeDisabled:\n return disabledClient{}, nil'),
    ])
    p = root / "internal/sms-gateway/modules/push/client.go"
    planned[p] += '''
// The appliance never initializes a network push client.
type disabledClient struct{}
func (disabledClient) Open(context.Context) error { return nil }
func (disabledClient) Close(context.Context) error { return nil }
func (disabledClient) Send(context.Context, []client.Message) ([]error, error) {
    return nil, errors.New("push disabled by appliance policy")
}
'''
    path = "internal/sms-gateway/modules/events/service.go"
    p = root / path
    original = p.read_text()
    start = original.index("\t\tif device.PushToken != nil {")
    end = original.index("\t\t// No push token, use SSE service", start)
    edit(path, [
        ('\t"github.com/android-sms-gateway/client-go/smsgateway"\n', ''),
        (original[start:end], ''),
        ('// No push token, use SSE service', '// Appliance: always use SSE, regardless of stored push tokens.'),
    ])
    helper = root / "internal/config/appliance_policy.go"
    planned[helper] = '''package config

import (
    "errors"
    "net"
    "strconv"
    "strings"
    "time"
    mysql "github.com/go-sql-driver/mysql"
)

// ApplianceDSN uses verified TLS; the driver must not fall back to plaintext.
func ApplianceDSN(d Database) (string, error) {
    if strings.TrimSpace(d.Host) == "" || d.Port < 1 || d.Port > 65535 ||
        d.User == "" || d.Password == "" || d.Database == "" ||
        d.Debug || d.Host == "localhost" || net.ParseIP(d.Host) != nil ||
        d.User == "sms" || d.Password == "sms" {
        return "", errors.New("explicit remote database configuration required")
    }
    loc, err := time.LoadLocation(d.Timezone)
    if err != nil { return "", errors.New("invalid database timezone") }
    cfg := mysql.NewConfig()
    cfg.User = d.User
    cfg.Passwd = d.Password
    cfg.Net = "tcp"
    cfg.Addr = net.JoinHostPort(d.Host, strconv.Itoa(d.Port))
    cfg.DBName = d.Database
    cfg.ParseTime = true
    cfg.Loc = loc
    cfg.TLSConfig = "true"
    cfg.Params = map[string]string{"charset": "utf8mb4"}
    return cfg.FormatDSN(), nil
}

func ValidateApplianceListen(address string) error {
    host, port, err := net.SplitHostPort(address)
    n, portErr := strconv.Atoi(port)
    if err != nil || portErr != nil || n < 1 || n > 65535 || host != "127.0.0.1" {
        return errors.New("explicit IPv4 loopback listener required")
    }
    return nil
}
'''
    test = root / "internal/config/appliance_policy_test.go"
    planned[test] = '''package config

import (
    "testing"
    mysql "github.com/go-sql-driver/mysql"
)

func TestApplianceDSN(t *testing.T) {
    d := Database{Host: "db.example.invalid", Port: 3306, User: "fixture", Password: "synthetic-only", Database: "fixture", Timezone: "UTC"}
    raw, err := ApplianceDSN(d)
    if err != nil { t.Fatal(err) }
    c, err := mysql.ParseDSN(raw)
    if err != nil { t.Fatal(err) }
    if c.TLSConfig != "true" || c.TLS == nil || c.TLS.InsecureSkipVerify || c.AllowFallbackToPlaintext || c.TLS.ServerName != d.Host {
        t.Fatal("verified TLS required")
    }
    d.Password = ""
    if _, err := ApplianceDSN(d); err == nil { t.Fatal("missing password accepted") }
}
func TestApplianceListen(t *testing.T) {
    if err := ValidateApplianceListen("127.0.0.1:38273"); err != nil { t.Fatal(err) }
    for _, address := range []string{":3000", "0.0.0.0:3000", "127.0.0.1:0", "[::]:3000"} {
        if ValidateApplianceListen(address) == nil { t.Fatal("invalid listen accepted") }
    }
}
'''
    push_test = root / "internal/sms-gateway/modules/push/appliance_policy_test.go"
    planned[push_test] = '''package push

import (
    "context"
    "testing"
    "github.com/android-sms-gateway/server/internal/sms-gateway/modules/push/client"
)

func TestApplianceDisabledClient(t *testing.T) {
    c, err := newClient(Config{Mode: ModeDisabled})
    if err != nil { t.Fatal(err) }
    if _, ok := c.(disabledClient); !ok { t.Fatal("unexpected push provider") }
    ctx := context.Background()
    if err := c.Open(ctx); err != nil { t.Fatal(err) }
    if _, err := c.Send(ctx, []client.Message{{Token: "fixture"}}); err == nil {
        t.Fatal("disabled push accepted send")
    }
    if err := c.Close(ctx); err != nil { t.Fatal(err) }
}
'''
    for p in (helper, test, push_test):
        if p.exists():
            raise SystemExit("BLOCKED: overlay file already exists")
    for p, content in planned.items():
        p.write_text(content)
    subprocess.run(["gofmt", "-w", *map(str, planned)], check=True)
    print("APPLIANCE_OVERLAY=APPLIED")

if __name__ == "__main__":
    main()
