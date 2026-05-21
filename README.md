# RowForge Core

A powerful, AI-driven, and rule-based engine for generating realistic test data for SQL databases.

This is the core library that powers RowForge. It can be used as a standalone Java library to generate data from SQL schemas programmatically.

## Features

- **AI-Powered Planning:** Leverages Large Language Models (LLMs) to intelligently map database columns to appropriate data generation functions.
- **Deterministic Logic:** Uses a powerful set of heuristics for common patterns (names, dates, addresses) to ensure fast and consistent data generation.
- **Relational Integrity:** Automatically respects foreign key constraints by topologically sorting tables and pooling parent primary keys.
- **Complex Correlations:** Supports derived values, conditional logic, and arithmetic expressions to create realistic relationships between columns in the same table.
- **Flexible Output:** Generates data in multiple formats, including SQL `INSERT` statements, CSV, and JSON.

## Installation

To use RowForge Core in your Maven project, add the following dependency to your `pom.xml`:

```xml
<dependency>
    <groupId>com.rowforge</groupId>
    <artifactId>rowforge-core</artifactId>
    <version>1.0.0</version>
</dependency>
```

## Basic Usage

Here's a simple example of how to use the `DataGenerator` to create data for a single table:

```java
import com.rowforge.core.DataGenerator;
import com.rowforge.core.AiPlanner;

public class Example {

    public static void main(String[] args) {
        // 1. Define your AI Planner (how to get a generation plan from an LLM)
        AiPlanner myAiPlanner = (tableName, columns) -> {
            // Your logic to call an LLM and return a GenerationPlan object
            // For this example, we'll return an empty plan.
            return new DataGenerator.GenerationPlan(new HashMap<>(), new ArrayList<>());
        };

        // 2. Create an instance of the DataGenerator
        DataGenerator dataGenerator = new DataGenerator(myAiPlanner);

        // 3. Define your SQL schema
        String sql = "CREATE TABLE users (id INT PRIMARY KEY, name VARCHAR(100), email VARCHAR(100));";

        // 4. Generate the data
        int rows = 10;
        String format = "CSV";
        String generatedData = dataGenerator.generate(sql, rows, format);

        // 5. Print the result
        System.out.println(generatedData);
    }
}
```

## Contributing

Contributions are welcome! Please feel free to submit a pull request or open an issue.

## License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.
