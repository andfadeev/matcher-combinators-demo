# Learning Clojure Testing with matcher-combinators

Author: You, learning Clojure on 2025-08-13

matcher-combinators is a Clojure/ClojureScript library that helps you make expressive assertions about nested data structures. It extends your test framework so you can declare the shape of data with readable, composable matchers and get pretty diffs when an assertion fails.

This post is a practical, tutorial-style guide to matcher-combinators: how to install it, how to use it with clojure.test (and briefly Midje), and how to match complex, real-world data. We’ll cover core matchers, default behaviors, overrides, transforming actual values before matching, performance tips, ClojureScript notes, and how to write your own matchers.

If you’re new to both Clojure and testing, this guide aims to be copy-paste friendly and progressively deep.


## Why matcher-combinators?

Plain equality is often too strict for tests involving nested maps, sequences, and sets. matcher-combinators lets you:

- Match only the parts you care about and ignore the rest.
- Combine predicates, regexes, and structural matchers.
- See clear, colorized diffs when a match fails.
- Use the same ideas across clojure.test and ClojureScript tests.

It turns expectations into declarative matchers that read like the shape of your data.


## Installation

This repo targets Clojure 1.8+ and supports ClojureScript.

With deps.edn (tools.deps):

```clojure
;; deps.edn
{:deps {nubank/matcher-combinators {:mvn/version "RELEASE"}}}
```

With Leiningen (project.clj):

```clojure
:dependencies [[nubank/matcher-combinators "RELEASE"]]
```

Tip: You can check the latest version badge in README or on Clojars:
https://clojars.org/nubank/matcher-combinators


## Quick start with clojure.test

matcher-combinators integrates with clojure.test by adding new directives to `is`:
- `match?` for asserting a match between expected (matcher) and actual (value/expression)
- `thrown-match?` for matching exception type and its data

Require the support namespace once in your test ns to activate it.

```clojure
(ns my.project.core-test
  (:require [clojure.test :refer [deftest is testing]]
            [matcher-combinators.test]            ;; enables match? and thrown-match?
            [matcher-combinators.matchers :as m]))

(deftest scalars-and-regex
  ;; Scalars default to equals
  (is (match? 37 (+ 29 8)))
  (is (match? "this string" (str "this" " " "string")))
  (is (match? :this/keyword (keyword "this" "keyword")))

  ;; Regex defaults to regex matching via re-find
  (is (match? #"fox" "The quick brown fox jumps over the lazy dog")))

(deftest explicit-matchers
  (is (match? (m/equals 37) (+ 29 8)))
  (is (match? (m/regex #"fox") "The quick brown fox jumps over the lazy dog")))

(deftest exceptions
  (is (thrown-match? clojure.lang.ExceptionInfo
                     {:foo 1}
                     (throw (ex-info "Boom!" {:foo 1 :bar 2}))))
```

Run tests with your preferred runner. In this repository, Babashka tasks are available:

```bash
bb test:clj   # Clojure tests
bb test:node  # ClojureScript tests (Node)
bb test:browser # CLJS in a browser (http://localhost:9158/)
```


## How defaults work (very important)

When you embed raw values inside a `match?` expectation, matcher-combinators applies default matchers:

- Scalars (numbers, strings, keywords, booleans), vectors, lists, sets: default to `equals`.
- Regex: defaults to `regex` (via `re-find`).
- Maps: default to `embeds` (subset, ignore unspecified keys).

Examples:

```clojure
; vectors (equals): order and length matter
(is (match? [1 odd?] [1 3]))

; sets (equals): multiset-ish matching; use set-equals for duplicates via seq
(is (match? #{odd? even?} #{1 2}))

; maps (embeds): only care about keys you specify
(is (match? {:name/first "Alfredo"}
            {:name/first  "Alfredo"
             :name/last   "da Rocha Viana"
             :name/suffix "Jr."}))
```

Nested behavior follows the same rule: inside a map, sub-maps also default to `embeds`, while nested vectors/sets default to `equals` unless overridden.


## Core structural matchers

- equals: strict structural equality for all types.
- nested-equals: like equals, but also overrides map defaults so nested maps use equals (not embeds).
- embeds: subset matching for maps, sequences, and sets (order-agnostic subset for sequences and sets).
- prefix: matches the first n items in a sequence.
- in-any-order: sequence matcher ignoring order (O(n!) complexity; avoid on long sequences).
- set-equals / set-embeds: like equals/embeds for sets, but you specify matchers using a sequence to allow duplicates.
- seq-of: every element of a sequence must match the given matcher (expects non-empty sequences).
- any-of: succeeds if any one of given matchers matches.
- all-of: succeeds if all of them match.
- regex: uses re-find against string actuals.
- within-delta: numeric tolerance matcher: expected ± delta.
- via: transform the actual before matching (very useful for parsing, sorting, or normalization).
- match-with: override default matchers based on predicates (e.g., make all vectors sort before comparison).

Examples across data types:

```clojure
; sequences
(is (match? (m/prefix [odd? 3]) [1 3 5]))
(is (match? (m/in-any-order [odd? odd? even?]) [1 2 3]))

; sets
(is (match? (m/set-equals [odd? odd? even?]) #{1 2 3}))

; nested datastructures
(is (match? {:band/members [{:name/first "Alfredo"}
                            {:name/first "Benedito"}]}
            {:band/members [{:name/first  "Alfredo"
                             :name/last   "da Rocha Viana"
                             :name/suffix "Jr."}
                            {:name/first "Benedito"
                             :name/last  "Lacerda"}]
             :band/recordings []}))

; transforming actual values with via
(let [result {:payloads ["{:foo :bar :baz :qux}"]}]
  (is (match? {:payloads [(m/via read-string {:foo :bar})]}
              result)))

; sorting actual vectors using match-with + via (can avoid expensive in-any-order)
(is (match? (m/match-with
             [vector? (fn [expected] (m/via sort expected))]
             {:payloads [1 2 3]})
            {:payloads (shuffle [3 2 1])}))

; numeric tolerance
(is (match? (m/within-delta 3.14 0.01) 3.145))
```


## Overriding defaults (equals vs embeds for maps)

Maps default to embeds, which is powerful but sometimes you want exact matching everywhere.

Naive approach (very verbose):

```clojure
(is (match? (m/equals {:a (m/equals {:b (m/equals {:c odd?})})})
            {:a {:b {:c 1}}}))

; Without m/equals, the default embeds would allow extra keys:
(is (match? {:a {:b {:c odd?}}}
            {:a {:b {:c 1 :extra-c 0} :extra-b 0} :extra-a 0}))
```

Better approach: use `nested-equals` to apply equals across nested maps:

```clojure
(is (match? (m/nested-equals {:a {:b {:c odd?}}})
            {:a {:b {:c 1}}}))
```


## Negative matchers (use sparingly)

- mismatch: negates a matcher; passes when the inner matcher fails.
- absent: for maps; matches only if a key is absent.

Readability note: negative logic can be harder to read; prefer positive assertions when possible.

```clojure
; prefer
(is (match? {:a any?} actual))

; avoid double-negation constructions
(is (match? (m/mismatch {:a m/absent}) actual))
```


## Exception matching with thrown-match?

`thrown-match?` lets you assert both the exception class and its ex-data (or other properties via matchers):

```clojure
(is (thrown-match? clojure.lang.ExceptionInfo
                   {:foo 1}
                   (throw (ex-info "Boom!" {:foo 1 :bar 2}))))
```


## Pretty diffs that help you fix tests faster

When a match fails, matcher-combinators prints a readable, colorized diff highlighting additions, removals, and mismatches. This is particularly helpful for large maps or nested collections. You don’t need to do anything special to enable this—just use `match?` and read the failure output.

Tips for readable diffs:
- Prefer explicit matchers (e.g., `seq-of`, `in-any-order`) when intent matters.
- Narrow the focus: use `embeds` for large structures to only verify the fields that matter.


## Performance considerations

- `in-any-order` and matching sets can be O(n!) because they try to find best matching pairs. Avoid for long collections. Consider:
  - Sorting the actual using `via` (e.g., `m/via sort expected`) combined with `equals`.
  - Matching a prefix or subset with `prefix` or `embeds`.
- `seq-of` expects non-empty sequences. If emptiness is possible, combine with `any-of` (e.g., `(any-of [] (seq-of ...))`).


## Writing your own matchers

You can implement the `Matcher` protocol for your own types. The key method is `-match`, which returns a map adhering to the result spec. See:

- Protocol: src/cljc/matcher_combinators/core.cljc (Matcher)
- Result shape: src/cljc/matcher_combinators/result.cljc

High-level steps:
1. Decide the external API for your matcher (e.g., `(my-matcher expected)` returns an object that implements Matcher).
2. Implement `-matcher-for` (often boilerplate) and `-name` (for pretty-printing).
3. Implement `-match` to compare expected vs actual and build a result map using helpers from `matcher-combinators.result`.

Once defined, your matcher composes with all other matchers.


## Standalone usage (outside a test framework)

Sometimes you want to use matchers without clojure.test. Use `matcher-combinators.standalone`:

```clojure
(require '[matcher-combinators.matchers :as m]
         '[matcher-combinators.standalone :as ms])

(ms/match (m/embeds {:a odd?}) {:a 1 :b 2})
;; => returns a match result you can inspect/print
```

This is useful for REPL exploration or building your own assertion layer.


## ClojureScript usage

The same matchers work in CLJS tests. Typical setup with Shadow-CLJS:

- Add nubank/matcher-combinators to your deps as above.
- Require `matcher-combinators.test` in your CLJS test namespaces.
- Use your preferred CLJS test runner. In this repo, see `:cljs-test` alias and bb tasks.

Example test ns (CLJS):

```clojure
(ns my.app.cljs-test
  (:require [cljs.test :refer [deftest is testing]]
            [matcher-combinators.test]
            [matcher-combinators.matchers :as m]))

(deftest works-in-cljs
  (is (match? {:x odd?} {:x 1 :y 2})))
```

Run via Node:
```bash
bb test:node
```

Or in a browser:
```bash
bb test:browser
# then open http://localhost:9158/
```


## Property-based testing

matcher-combinators pairs nicely with test.check. You can generate data and still assert the shape using matchers:

```clojure
(require '[clojure.test.check.clojure-test :refer [defspec]]
         '[clojure.test.check.properties :as prop]
         '[clojure.test.check.generators :as gen]
         '[matcher-combinators.test]
         '[matcher-combinators.matchers :as m])

(defspec addition-is-commutative 50
  (prop/for-all [a gen/small-integer
                 b gen/small-integer]
    (match? (m/equals (+ b a)) (+ a b))))
```

In more complex cases, use `embeds`, `seq-of`, or regex to capture invariants of your generators.


## Midje support (deprecated but still shipped)

matcher-combinators used to integrate more directly with Midje. Support is now deprecated; the `matcher-combinators.midje` namespace is still published to avoid breaking existing users, but Midje isn’t a transitive dependency. Prefer clojure.test moving forward.


## Troubleshooting and tips

- I matched a map but extra keys were allowed—why? Maps default to `embeds`. Use `nested-equals` or wrap with `m/equals` if you need exact key matching.
- My sequence test is slow: Check if you used `in-any-order` on a long sequence. Consider sorting the actual with `via` + `equals`.
- My set test failed after adding a duplicate predicate: Use `set-equals` with a sequence to preserve duplicates (e.g., `(m/set-equals [odd? odd? even?])`).
- My `seq-of` test fails on empty seqs: `seq-of` expects non-empty; combine with `(any-of [] (seq-of ...))` if empty is acceptable.
- How do I see what default matcher is used? `(matcher-combinators.matchers/matcher-for value)` returns the matcher function.


## Putting it all together: a realistic example

Suppose your function returns a rich API response:

```clojure
(defn fetch-user [id]
  ;; imagine it calls an external service
  {:user/id id
   :user/name {:first "Alfredo" :last "da Rocha Viana"}
   :user/roles ["admin" "editor"]
   :http {:status 200 :headers {"x-request-id" "abc"}}
   :raw "{:foo :bar :baz :qux}"})

(deftest response-shape
  (is (match? {:user/id int?
               :user/name {:first #"^[A-Z].+"}
               :user/roles (m/in-any-order ["editor" "admin"]) ; order doesn't matter
               :http {:status 200}
               :raw (m/via read-string {:foo :bar})}
              (fetch-user 123))))
```

This test:
- Checks exact id type, name format via regex, unordered roles, subset of http fields, and parses the raw string before matching.
- Will produce a helpful diff if any of these assumptions are violated.


## Running the project’s own tests

In this repository:

```bash
bb test:clj    # clojure.test (Clojure)
bb test:midje  # Midje tests (still present, but support deprecated)
bb test:node   # cljs.test (Node)
bb test:browser
```

You can also start an nREPL with `bb dev` (requires Babashka installed) for REPL-driven development.


## Further reading

- README with more examples: ./README.md
- API docs on cljdoc: https://cljdoc.org/d/nubank/matcher-combinators/
- Clojurians Slack: #matcher-combinators channel


## Conclusion

matcher-combinators brings clarity and power to tests that assert shapes of data. Start simple with default matchers, then leverage structural matchers like `embeds`, `nested-equals`, `seq-of`, and helpers like `via` and `match-with` as your needs grow. With better diffs and less boilerplate, you’ll write tests that are both robust and readable.
