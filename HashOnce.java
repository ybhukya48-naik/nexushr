import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
public class HashOnce {
  public static void main(String[] args) {
    BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    System.out.println("HR=" + encoder.encode("Hr@1234"));
    System.out.println("ADMIN=" + encoder.encode("Super@1234"));
  }
}
