package export

import (
	"bytes"
	"context"
	"encoding/csv"
	"encoding/json"
	"errors"
	"fmt"
	"sort"
	"strconv"
	"strings"

	"github.com/pretendgineering/famlogic/server/internal/health"
	"github.com/pretendgineering/famlogic/server/internal/ledger"
	"github.com/pretendgineering/famlogic/server/internal/records"
)

// Budget and Health are the two modules the spec says must be locked: "encryption is required when sensitive data
// is included". An export that names either is refused without a password.

// ErrNeedsPassword is returned for a request that names Budget or Health and has no password.
var ErrNeedsPassword = errors.New("Budget and Health hold private figures, so their export has to be locked. Choose a password of at least 12 characters, or leave them out.")

const (
	ModBudget = "budget"
	ModHealth = "health"
)

func sensitive(id string) bool { return id == ModBudget || id == ModHealth }

// needsLock reports whether the request names a module that has to be locked and has no password.
func (r Request) needsLock() bool {
	if r.Password != "" {
		return false
	}
	for _, m := range r.Modules {
		if sensitive(m) {
			return true
		}
	}
	return false
}

// Ledger is what the export reads from the personal budget.
type Ledger interface {
	Accounts(ctx context.Context, a records.Actor) ([]ledger.Account, []ledger.CurrencyTotal, error)
	Categories(ctx context.Context, a records.Actor) ([]ledger.Category, error)
	Transactions(ctx context.Context, a records.Actor, account, from, to string, limit int) ([]ledger.Transaction, error)
}

// Health is what the export reads from the person's own health records.
type Health interface {
	List(ctx context.Context, a records.Actor, f health.Filter) ([]health.Entry, error)
	ListMedicines(ctx context.Context, a records.Actor) ([]health.Medicine, error)
	ListDoses(ctx context.Context, a records.Actor, medicine string) ([]health.Dose, error)
	ListConditions(ctx context.Context, a records.Actor) ([]health.Condition, error)
	ListAppointments(ctx context.Context, a records.Actor) ([]health.Appointment, error)
	ListIllnesses(ctx context.Context, a records.Actor) ([]health.Illness, error)
}

// csvText makes a free-text field safe to open in a spreadsheet: a cell that begins with a character a
// spreadsheet reads as a formula gets a quote in front, so a payee named "=1+1" stays words.
func csvText(s string) string {
	if s != "" && strings.ContainsRune("=+-@\t\r", rune(s[0])) {
		return "'" + s
	}
	return s
}

func minor(n int64) string { return strconv.FormatInt(n, 10) }

// budgetOff reports whether an error only means the module is turned off or not allowed for this person.
func budgetOff(err error) bool {
	return errors.Is(err, ledger.ErrOff) || errors.Is(err, ledger.ErrNotAllowed)
}

func (s *Service) budgetParts(ctx context.Context, a records.Actor, r Request) ([]ledger.Account, []ledger.Transaction, []ledger.Category, bool, error) {
	accts, _, err := s.Ledger.Accounts(ctx, a)
	if budgetOff(err) {
		return nil, nil, nil, true, nil
	}
	if err != nil {
		return nil, nil, nil, false, err
	}
	cats, err := s.Ledger.Categories(ctx, a)
	if err != nil {
		return nil, nil, nil, false, err
	}
	var txns []ledger.Transaction
	// One call for all accounts, without the cap an on-screen list has: an export is whole.
	txns, err = s.Ledger.Transactions(ctx, a, "", r.From, r.To, ledger.AllTransactions)
	if err != nil {
		return nil, nil, nil, false, err
	}
	return accts, txns, cats, false, nil
}

func (s *Service) writeBudget(ctx context.Context, a records.Actor, r Request, b *bundle, counts map[string]int) error {
	accts, txns, cats, off, err := s.budgetParts(ctx, a, r)
	if err != nil {
		return err
	}
	counts[ModBudget] = len(txns)
	if off {
		return b.add("budget/README.txt", "", []byte("Budget is switched off for this group, or you cannot use it, so there is nothing to export.\n"))
	}
	var ab bytes.Buffer
	aw := csv.NewWriter(&ab)
	_ = aw.Write([]string{"id", "name", "kind", "currency", "opening_balance_minor_units", "balance_minor_units", "archived"})
	for _, x := range accts {
		_ = aw.Write([]string{x.ID, csvText(x.Name), x.Kind, x.Currency, minor(x.Opening), minor(x.Balance), strconv.FormatBool(x.Archived)})
	}
	aw.Flush()
	if err := b.add("budget/accounts.csv", "", ab.Bytes()); err != nil {
		return err
	}
	var cb bytes.Buffer
	cw := csv.NewWriter(&cb)
	_ = cw.Write([]string{"id", "name", "flow", "parent_id", "archived"})
	for _, x := range cats {
		_ = cw.Write([]string{x.ID, csvText(x.Name), x.Flow, x.ParentID, strconv.FormatBool(x.Archived)})
	}
	cw.Flush()
	if err := b.add("budget/categories.csv", "", cb.Bytes()); err != nil {
		return err
	}
	sort.SliceStable(txns, func(i, j int) bool { return txns[i].Date < txns[j].Date })
	var tb, sb bytes.Buffer
	tw, sw := csv.NewWriter(&tb), csv.NewWriter(&sb)
	_ = tw.Write([]string{"id", "account_id", "date", "currency", "amount_minor_units", "payee", "note", "category_id", "status", "transfer_id"})
	_ = sw.Write([]string{"transaction_id", "category_id", "amount_minor_units"})
	for _, t := range txns {
		_ = tw.Write([]string{t.ID, t.AccountID, t.Date, t.Currency, minor(t.Amount), csvText(t.Payee), csvText(t.Note), t.CategoryID, t.Status, t.TransferID})
		for _, sp := range t.Splits {
			_ = sw.Write([]string{t.ID, sp.CategoryID, minor(sp.Amount)})
		}
	}
	tw.Flush()
	sw.Flush()
	note := "Money in is positive and money out negative. Amounts are whole minor units, so 1234 is 12.34."
	if err := b.add("budget/transactions.csv", note, tb.Bytes()); err != nil {
		return err
	}
	return b.add("budget/splits.csv", "", sb.Bytes())
}

func (s *Service) writeHealth(ctx context.Context, a records.Actor, r Request, b *bundle, counts map[string]int) error {
	entries, err := s.Health.List(ctx, a, health.Filter{From: r.From, To: r.To, Limit: 1000})
	offOrNo := func(err error) bool {
		return errors.Is(err, health.ErrNotAllowed)
	}
	if offOrNo(err) {
		counts[ModHealth] = 0
		return b.add("health/README.txt", "", []byte("Health is switched off for this group, or you cannot use it, so there is nothing to export.\n"))
	}
	if err != nil {
		return err
	}
	meds, err := s.Health.ListMedicines(ctx, a)
	if err != nil && !offOrNo(err) {
		return err
	}
	type medOut struct {
		health.Medicine
		Doses []health.Dose
	}
	var medsOut []medOut
	for _, m := range meds {
		ds, err := s.Health.ListDoses(ctx, a, m.ID)
		if err != nil && !offOrNo(err) {
			return err
		}
		medsOut = append(medsOut, medOut{m, ds})
	}
	conds, err := s.Health.ListConditions(ctx, a)
	if err != nil && !offOrNo(err) {
		return err
	}
	appts, err := s.Health.ListAppointments(ctx, a)
	if err != nil && !offOrNo(err) {
		return err
	}
	ills, err := s.Health.ListIllnesses(ctx, a)
	if err != nil && !offOrNo(err) {
		return err
	}
	counts[ModHealth] = len(entries) + len(meds) + len(conds) + len(appts) + len(ills)
	all, _ := json.MarshalIndent(map[string]any{
		"note":         "Your own health records only. Records a carer keeps about someone else, and what others keep about you, are not here.",
		"entries":      entries,
		"medicines":    medsOut,
		"conditions":   conds,
		"appointments": appts,
		"illnesses":    ills,
	}, "", "  ")
	if err := b.add("health/health.json", "", append(all, '\n')); err != nil {
		return err
	}
	var eb bytes.Buffer
	w := csv.NewWriter(&eb)
	_ = w.Write([]string{"id", "kind", "metric", "value", "unit", "at", "from", "quality", "nap", "source", "note"})
	for _, e := range entries {
		_ = w.Write([]string{e.ID, e.Kind, csvText(e.Metric), csvText(e.Value), csvText(e.Unit), e.At, e.From, strconv.Itoa(e.Quality), strconv.FormatBool(e.Nap), e.Source, csvText(e.Note)})
	}
	w.Flush()
	return b.add("health/entries.csv", fmt.Sprintf("%d figures; the dates you chose limit them", len(entries)), eb.Bytes())
}
