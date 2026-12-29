package io.mtgscorer.api.testdb;

import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;

/**
 * Records the SQL the application's data source executes, with its bound parameters, so a test can
 * replay any statement under {@code EXPLAIN} without knowing its text. Wraps the context's data
 * source; recording happens only between {@link #record} calls, on the calling thread.
 */
public class StatementRecorder implements BeanPostProcessor {
  /** A parameter binding call, replayed as is on the explaining statement. */
  public record Binding(Method method, Object[] arguments) {}

  public record Recorded(String sql, List<Binding> bindings) {}

  private static final Set<String> NOT_PARAMETERS =
      Set.of(
          "setFetchSize",
          "setMaxRows",
          "setLargeMaxRows",
          "setQueryTimeout",
          "setFetchDirection",
          "setPoolable",
          "setCursorName",
          "setEscapeProcessing",
          "setMaxFieldSize");

  private final ThreadLocal<List<Recorded>> recording = new ThreadLocal<>();
  private DataSource target;

  /** Runs {@code work} and returns it with every statement it executed, in order. */
  public <T> Result<T> record(Supplier<T> work) {
    List<Recorded> statements = new ArrayList<>();
    recording.set(statements);
    try {
      return new Result<>(work.get(), List.copyOf(statements));
    } finally {
      recording.remove();
    }
  }

  public record Result<T>(T value, List<Recorded> statements) {}

  /** The unwrapped data source, for running explanations outside the recording. */
  public DataSource target() {
    return target;
  }

  @Override
  public Object postProcessAfterInitialization(Object bean, String name) {
    if (bean instanceof DataSource source && !(bean instanceof Recording)) {
      target = source;
      return new Recording(source);
    }
    return bean;
  }

  private void add(Recorded statement) {
    List<Recorded> statements = recording.get();
    if (statements != null) statements.add(statement);
  }

  private final class Recording implements DataSource {
    private final DataSource delegate;

    Recording(DataSource delegate) {
      this.delegate = delegate;
    }

    @Override
    public Connection getConnection() throws SQLException {
      return connection(delegate.getConnection());
    }

    @Override
    public Connection getConnection(String user, String password) throws SQLException {
      return connection(delegate.getConnection(user, password));
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
      return delegate.getLogWriter();
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
      delegate.setLogWriter(out);
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
      delegate.setLoginTimeout(seconds);
    }

    @Override
    public int getLoginTimeout() throws SQLException {
      return delegate.getLoginTimeout();
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
      return delegate.getParentLogger();
    }

    @Override
    public <T> T unwrap(Class<T> type) throws SQLException {
      return type.isInstance(delegate) ? type.cast(delegate) : delegate.unwrap(type);
    }

    @Override
    public boolean isWrapperFor(Class<?> type) throws SQLException {
      return type.isInstance(delegate) || delegate.isWrapperFor(type);
    }
  }

  private Connection connection(Connection connection) {
    return proxy(
        Connection.class,
        connection,
        (proxy, method, arguments) -> {
          Object result = invoke(connection, method, arguments);
          if (result instanceof PreparedStatement prepared
              && method.getName().equals("prepareStatement"))
            return prepared(prepared, (String) arguments[0]);
          if (result instanceof Statement statement && method.getName().equals("createStatement"))
            return statement(statement);
          return result;
        });
  }

  private PreparedStatement prepared(PreparedStatement statement, String sql) {
    Map<Integer, Binding> bindings = new TreeMap<>();
    return proxy(
        PreparedStatement.class,
        statement,
        (proxy, method, arguments) -> {
          String name = method.getName();
          if (name.startsWith("set")
              && !NOT_PARAMETERS.contains(name)
              && arguments != null
              && arguments.length >= 2
              && arguments[0] instanceof Integer index)
            bindings.put(index, new Binding(method, arguments.clone()));
          if (name.equals("clearParameters")) bindings.clear();
          if ((name.equals("executeQuery")
                  || name.equals("execute")
                  || name.equals("executeUpdate"))
              && (arguments == null || arguments.length == 0))
            add(new Recorded(sql, List.copyOf(bindings.values())));
          return invoke(statement, method, arguments);
        });
  }

  private Statement statement(Statement statement) {
    return proxy(
        Statement.class,
        statement,
        (proxy, method, arguments) -> {
          if (method.getName().startsWith("execute")
              && arguments != null
              && arguments.length >= 1
              && arguments[0] instanceof String sql) add(new Recorded(sql, List.of()));
          return invoke(statement, method, arguments);
        });
  }

  private static Object invoke(Object target, Method method, Object[] arguments) throws Throwable {
    try {
      return method.invoke(target, arguments);
    } catch (InvocationTargetException failure) {
      throw failure.getCause();
    }
  }

  @SuppressWarnings("unchecked")
  private static <T> T proxy(Class<T> type, T target, InvocationHandler handler) {
    return (T)
        Proxy.newProxyInstance(
            StatementRecorder.class.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, arguments) -> {
              if (method.getName().equals("unwrap")
                  && arguments != null
                  && arguments[0] instanceof Class<?> wanted
                  && wanted.isInstance(target)) return target;
              return handler.invoke(proxy, method, arguments);
            });
  }
}
