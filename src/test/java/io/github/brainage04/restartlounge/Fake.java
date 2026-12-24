/*
 * Copyright (C) 2026 brainage04
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package io.github.brainage04.restartlounge;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * Records every call made on the interface instances it backs and answers from a table by method name. Unanswered calls
 * return the instance itself where the type fits (builders), an empty Optional, a fresh fake for other interfaces,
 * or zero, false or null.
 */
public final class Fake implements InvocationHandler {

  private static final Map<Class<?>, Object> PRIMITIVE_DEFAULTS = Map.of(
      boolean.class, false, byte.class, (byte) 0, short.class, (short) 0, char.class, (char) 0,
      int.class, 0, long.class, 0L, float.class, 0.0f, double.class, 0.0
  );

  private final Map<String, Function<Object[], Object>> answers = new HashMap<>();
  private final List<Call> calls = new CopyOnWriteArrayList<>();

  public record Call(String method, Object[] args) {
  }

  public static <T> T of(Class<T> type, Fake handler) {
    return type.cast(Proxy.newProxyInstance(Fake.class.getClassLoader(), new Class<?>[] {type}, handler));
  }

  public static <T> T of(Class<T> type) {
    return of(type, new Fake());
  }

  public Fake answer(String method, Function<Object[], Object> answer) {
    this.answers.put(method, answer);
    return this;
  }

  public List<Object[]> calls(String method) {
    return this.calls.stream().filter(call -> call.method().equals(method)).map(Call::args).toList();
  }

  @Override
  public Object invoke(Object proxy, Method method, Object[] args) {
    Object[] arguments = args == null ? new Object[0] : args;
    if (method.getDeclaringClass() == Object.class) {
      return switch (method.getName()) {
        case "equals" -> proxy == arguments[0];
        case "hashCode" -> System.identityHashCode(proxy);
        default -> "Fake " + proxy.getClass().getInterfaces()[0].getSimpleName();
      };
    }

    this.calls.add(new Call(method.getName(), arguments));
    Function<Object[], Object> answer = this.answers.get(method.getName());
    if (answer != null) {
      return answer.apply(arguments);
    }

    Class<?> type = method.getReturnType();
    if (type == void.class) {
      return null;
    } else if (type.isPrimitive()) {
      return PRIMITIVE_DEFAULTS.get(type);
    } else if (type != Object.class && type.isInstance(proxy)) {
      return proxy;
    } else if (type == Optional.class) {
      return Optional.empty();
    } else if (type.isInterface()) {
      return of(type);
    } else {
      return null;
    }
  }
}
