package org.opendcs.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class SimpleDataSourceTest
{
    private final SQLException refusal = new SQLException("Listener refused", null, 12516);

    @Test
    void validatesOracleRetryConfiguration()
    {
        String property = "opendcs.test.oracle.retry12516";
        String url = "jdbc:oracle:thin:@localhost/example";
        String previous = System.clearProperty(property);
        try
        {
            assertEquals(0, SimpleDataSource.retryDelaySeconds(url));
            System.setProperty(property, "0");
            assertEquals(0, SimpleDataSource.retryDelaySeconds(url));
            System.setProperty(property, "10");
            assertEquals(10, SimpleDataSource.retryDelaySeconds(url));
            System.setProperty(property, "-1");
            assertThrows(IllegalArgumentException.class, () -> SimpleDataSource.retryDelaySeconds(url));
            System.setProperty(property, "invalid");
            assertThrows(IllegalArgumentException.class, () -> SimpleDataSource.retryDelaySeconds(url));
            assertEquals(0, SimpleDataSource.retryDelaySeconds("jdbc:postgresql:example"));
        }
        finally
        {
            if (previous == null)
            {
                System.clearProperty(property);
            }
            else
            {
                System.setProperty(property, previous);
            }
        }
    }

    @Test
    void retriesOnceAfterConfiguredDelay() throws SQLException
    {
        AtomicInteger attempts = new AtomicInteger();
        SimpleDataSource.openConnection(() ->
        {
            if (attempts.incrementAndGet() == 1)
            {
                throw refusal;
            }
            return null;
        }, 10, millis -> assertEquals(10_000L, millis));
        assertEquals(2, attempts.get());
    }

    @Test
    void reportsSecondFailure()
    {
        AtomicInteger attempts = new AtomicInteger();
        SQLException secondFailure = new SQLException("Second failure", null, 12516);
        SQLException result = assertThrows(SQLException.class, () -> SimpleDataSource.openConnection(() ->
        {
            throw attempts.incrementAndGet() == 1 ? refusal : secondFailure;
        }, 10, millis -> {}));
        assertSame(secondFailure, result);
        assertEquals(2, attempts.get());
    }

    @Test
    void propagatesFailuresWithoutRetryWhenDisabledOrUnrelated()
    {
        SQLException unrelated = new SQLException("Unrelated", null, 1017);
        assertSame(refusal, assertThrows(SQLException.class,
            () -> SimpleDataSource.openConnection(() -> { throw refusal; }, 0,
                millis -> { throw new AssertionError("Unexpected retry"); })));
        assertSame(unrelated, assertThrows(SQLException.class,
            () -> SimpleDataSource.openConnection(() -> { throw unrelated; }, 10,
                millis -> { throw new AssertionError("Unexpected retry"); })));
    }

    @Test
    void restoresInterruptAndPropagatesRefusal()
    {
        try
        {
            assertSame(refusal, assertThrows(SQLException.class,
                () -> SimpleDataSource.openConnection(() -> { throw refusal; }, 10,
                    millis -> { throw new InterruptedException(); })));
            assertTrue(Thread.currentThread().isInterrupted());
        }
        finally
        {
            Thread.interrupted();
        }
    }
}
