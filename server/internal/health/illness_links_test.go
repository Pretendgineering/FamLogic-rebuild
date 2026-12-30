package health

import "testing"

// A reading and a dose can be tied to an episode instead of typed again: only the person's own, worded as they typed
// them, kept when the record is gone, and never in a carer's view.
func TestIllnessLinksOnlyOwnReadingsAndDosesAndNeverReachACarer(t *testing.T) {
	f, ctx := newFx(t)
	temp, err := f.h.Add(ctx, f.robin, Input{Kind: "measure", Metric: "temperature", Value: "38.2", Unit: "C", At: "2026-12-20T08:00:00Z", ChangeID: cid()})
	if err != nil {
		t.Fatal(err)
	}
	theirs, err := f.h.Add(ctx, f.casey, Input{Kind: "measure", Metric: "temperature", Value: "37.0", Unit: "C", At: "2026-12-20T08:00:00Z", ChangeID: cid()})
	if err != nil {
		t.Fatal(err)
	}
	med, err := f.h.AddMedicine(ctx, f.robin, MedicineInput{Name: "Ibuprofen", Dose: "200 mg", ChangeID: cid()})
	if err != nil {
		t.Fatal(err)
	}
	dose, _, err := f.h.AddDose(ctx, f.robin, med.ID, DoseInput{At: "2026-12-20T09:00:00Z", Outcome: "taken", ChangeID: cid()})
	if err != nil {
		t.Fatal(err)
	}
	if _, err := f.h.AddIllness(ctx, f.robin, IllnessInput{Title: "Cold", Started: "2026-12-19", Links: []string{theirs.ID}, ChangeID: cid()}); err == nil {
		t.Fatal("linked someone else's reading")
	}
	if _, err := f.h.AddIllness(ctx, f.robin, IllnessInput{Title: "Cold", Started: "2026-12-19", Links: []string{med.ID}, ChangeID: cid()}); err == nil {
		t.Fatal("linked a medicine record")
	}
	if _, err := f.h.AddIllness(ctx, f.robin, IllnessInput{Title: "Cold", Started: "2026-12-19", Links: []string{temp.ID, temp.ID}, ChangeID: cid()}); err == nil {
		t.Fatal("linked the same reading twice")
	}
	il, err := f.h.AddIllness(ctx, f.robin, IllnessInput{Title: "Cold", Started: "2026-12-19", Links: []string{temp.ID, dose.ID}, ChangeID: cid()})
	if err != nil || len(il.Links) != 2 || len(il.Linked) != 2 {
		t.Fatalf("add: %+v %v", il, err)
	}
	want := map[string]string{temp.ID: "reading temperature 38.2 C 2026-12-20", dose.ID: "dose Ibuprofen taken 2026-12-20"}
	for _, l := range il.Linked {
		if got := l.Kind + " " + l.Text + " " + l.On; got != want[l.ID] {
			t.Fatalf("wording: %q want %q", got, want[l.ID])
		}
	}
	// Taking all links off, then one back; a removed reading drops out of the words but never breaks the episode.
	if il, err = f.h.EditIllness(ctx, f.robin, il.ID, il.Revision, IllnessEdit{Links: &[]string{}}, cid()); err != nil || len(il.Links) != 0 {
		t.Fatalf("clear: %+v %v", il, err)
	}
	if il, err = f.h.EditIllness(ctx, f.robin, il.ID, il.Revision, IllnessEdit{Links: &[]string{temp.ID}}, cid()); err != nil || len(il.Linked) != 1 {
		t.Fatalf("one back: %+v %v", il, err)
	}
	if err := f.h.Remove(ctx, f.robin, temp.ID); err != nil {
		t.Fatal(err)
	}
	list, err := f.h.ListIllnesses(ctx, f.robin)
	if err != nil || len(list) != 1 || len(list[0].Linked) != 0 {
		t.Fatalf("after removing the reading: %+v %v", list, err)
	}
	// A carer who may read episodes sees the episode, never what it links to.
	if il, err = f.h.EditIllness(ctx, f.robin, il.ID, il.Revision, IllnessEdit{Links: &[]string{dose.ID}}, cid()); err != nil {
		t.Fatal(err)
	}
	if _, err := f.h.NameCarer(ctx, f.robin, CareInput{Subject: f.robinMem, Carer: f.julesMem, Sections: []string{SectionConditions}, ReadEpisodes: true}); err != nil {
		t.Fatal(err)
	}
	seen, err := f.h.ReadFor(ctx, f.jules, f.robinMem)
	if err != nil || len(seen.Illnesses) != 1 {
		t.Fatalf("the carer's view: %+v %v", seen, err)
	}
	if len(seen.Illnesses[0].Links) != 0 || len(seen.Illnesses[0].Linked) != 0 {
		t.Fatalf("a carer saw the links: %+v", seen.Illnesses[0])
	}
}
