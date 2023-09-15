package com.jam2in;

import com.jam2in.session.data.arcus.EnableArcusHttpSession;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableArcusHttpSession
public class SampleApplication {
  public static void main(String[] args) {
	SpringApplication.run(SampleApplication.class, args);
  }
}
