(ns matcher-combinators-demo.core-test
  (:require [clojure.test :refer :all]
            [matcher-combinators-demo.core :refer :all]
            [matcher-combinators.test]
            [matcher-combinators.matchers :as m])
  (:import (clojure.lang ExceptionInfo)
           (java.time Instant)))

(defn store-item
  [item]
  (merge item
         {:id (random-uuid)
          :createdAt (Instant/now)
          :updatedAt (Instant/now)}))

(deftest store-item-test
  (testing "without matchers"
    (let [name "something"
          quantity 10
          stored-item (store-item {:name name
                                   :quantity quantity})]

      (is (= {:quantity 10
              :name name} (dissoc stored-item :id :createdAt :updatedAt)))
      (is (uuid? (:id stored-item)))
      (is (instance? Instant (:createdAt stored-item)))
      (is (instance? Instant (:updatedAt stored-item)))))
  (testing "with matchers"
    (let [name "something"
          quantity 10
          stored-item (store-item {:name name
                                   :quantity quantity})]
      (is (match? {:id uuid?
                   :quantity quantity
                   :name name
                   :createdAt inst?
                   :updatedAt inst?} stored-item)))))

(deftest scalars-and-regex
  (is (match? 37 (+ 29 8)))
  (is (match? "this string" (str "this" " " "string")))
  (is (match? :this/keyword (keyword "this" "keyword")))

  (is (match? #"fox" "The quick brown fox jumps over the lazy dog")))

(deftest explicit-matchers
  (is (match? (m/equals 37) (+ 29 8)))
  (is (match? (m/regex #"fox") "The quick brown fox jumps over the lazy dog")))

(deftest exceptions
  (is (thrown-match?
        ExceptionInfo
        {:foo 1}
        (throw (ex-info "Boom!" {:foo 1 :bar 2})))))

(deftest defaults
  (testing "vectors (equals): order and length matter"
    (is (match? [1 odd?] [1 3])))
  (testing "sets (equals): multiset-ish matching; use set-equals for duplicates via seq"
    (is (match? #{odd? even?} #{1 2})))
  (testing "maps (embeds): only care about keys you specify"
    (is (match? {:firstName "Alfredo"}
                {:firstName  "Alfredo"
                 :lastName   "da Rocha Viana"
                 :nameSuffix "Jr."}))))

(deftest data-structures
  (testing "sequences"
    (is (match? (m/prefix [odd? 3]) [1 3 5]))
    (is (match? (m/in-any-order [odd? odd? even?]) [1 2 3])))

  (testing "sets"
    (is (match? (m/set-equals [odd? odd? even?]) #{1 2 3})))

  (testing "nested datastructures"
    (is (match? {:band/members [{:name/first "Alfredo"}
                                {:name/first "Benedito"}]}
                {:band/members [{:name/first "Alfredo"
                                 :name/last "da Rocha Viana"
                                 :name/suffix "Jr."}
                                {:name/first "Benedito"
                                 :name/last "Lacerda"}]
                 :band/recordings []})))

  (testing "transforming actual values with via"
    (let [result {:payloads ["{:foo :bar :baz :qux}"]}]
      (is (match? {:payloads [(m/via read-string {:foo :bar})]}
                  result))))

  (testing "sorting actual vectors using match-with + via (can avoid expensive in-any-order)"
    (is (match? (m/match-with
                  [vector? (fn [expected] (m/via sort expected))]
                  {:payloads [1 2 3]})
                {:payloads (shuffle [3 2 1])})))

  (testing "numeric tolerance"
    (is (match? (m/within-delta 3.14 0.01) 3.145))))


