package eu.ciechanowiec.airness.governance.notices;

/**
 * How the notices and the product license refer to the product in their prose: by its name, or as "this product"
 * when it has none.
 *
 * @param name the product's name without its version, empty when it has none
 */
record ProductName(String name) {

    private static final String UNNAMED = "this product";

    /**
     * The product as the subject that opens a sentence.
     *
     * @return the name, or "This product"
     */
    String subject() {
        return this.name.isBlank() ? "This product" : this.name;
    }

    /**
     * The product within a sentence.
     *
     * @return the name, or "this product"
     */
    String object() {
        return this.name.isBlank() ? UNNAMED : this.name;
    }
}
