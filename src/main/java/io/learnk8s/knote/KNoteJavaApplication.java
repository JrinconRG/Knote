package io.learnk8s.knote;

import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.GetObjectArgs;
import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.errors.MinioException;
import jakarta.annotation.PostConstruct;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.apache.commons.io.IOUtils;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@SpringBootApplication
public class KNoteJavaApplication {

	public static void main(String[] args) {
		System.out.println("MONGO_URL = " + System.getenv("MONGO_URL"));
		SpringApplication.run(KNoteJavaApplication.class, args);
	}

}

@Document(collection = "notes")
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
class Note {
	@Id
	private String id;
	private String description;

	@Override
	public String toString() {
		return description;
	}
}

interface NotesRepository extends MongoRepository<Note, String> {}

@Controller
@EnableConfigurationProperties(KnoteProperties.class)
class KNoteController {

	private MinioClient minioClient;

	@Autowired
	private NotesRepository notesRepository;

	@Autowired
	private KnoteProperties properties;

	private final Parser parser = Parser.builder().build();
	private final HtmlRenderer renderer = HtmlRenderer.builder().build();

	@PostConstruct
	public void init() throws InterruptedException {
		initMinio();
	}

	@GetMapping("/")
	public String index(Model model) {
		getAllNotes(model);
		return "index";
	}

	private void getAllNotes(Model model) {
		List<Note> notes = notesRepository.findAll();
		Collections.reverse(notes);
		model.addAttribute("notes", notes);
	}

	private void saveNote(String description, Model model) {
		if (description != null && !description.trim().isEmpty()) {
			Node document = parser.parse(description.trim());
			String html = renderer.render(document);
			notesRepository.save(new Note(null, html));
			model.addAttribute("description", "");
		}
	}

	@PostMapping("/note")
	public String saveNotes(@RequestParam("image") MultipartFile file,
							@RequestParam String description,
							@RequestParam(required = false) String publish,
							@RequestParam(required = false) String upload,
							Model model) throws Exception {

		if ("Publish".equals(publish)) {
			saveNote(description, model);
			getAllNotes(model);
			return "redirect:/";
		}

		if ("Upload".equals(upload)) {
			if (file != null && file.getOriginalFilename() != null && !file.getOriginalFilename().isEmpty()) {
				uploadImage(file, description, model);
			}
			getAllNotes(model);
			return "index";
		}
		return "index";
	}

	private void uploadImage(MultipartFile file, String description, Model model) throws Exception {
		String fileId = UUID.randomUUID().toString() + "." + file.getOriginalFilename().split("\\.")[1];

		minioClient.putObject(
				PutObjectArgs.builder()
						.bucket(properties.getMinioBucket())
						.object(fileId)
						.stream(file.getInputStream(), file.getSize(), -1)
						.contentType(file.getContentType())
						.build()
		);

		model.addAttribute("description",
				description + " ![](/img/" + fileId + ")");
	}

	@GetMapping(value = "/img/{name}", produces = MediaType.IMAGE_PNG_VALUE)
	public @ResponseBody byte[] getImageByName(@PathVariable String name) throws Exception {
		InputStream imageStream = minioClient.getObject(
				GetObjectArgs.builder()
						.bucket(properties.getMinioBucket())
						.object(name)
						.build()
		);
		return IOUtils.toByteArray(imageStream);
	}

	private void initMinio() throws InterruptedException {
		boolean success = false;
		while (!success) {
			try {
				minioClient = MinioClient.builder()
						.endpoint("http://" + properties.getMinioHost() + ":9000")
						.credentials(properties.getMinioAccessKey(), properties.getMinioSecretKey())
						.build();

				boolean isExist = minioClient.bucketExists(
						BucketExistsArgs.builder().bucket(properties.getMinioBucket()).build()
				);

				if (!isExist) {
					minioClient.makeBucket(
							MakeBucketArgs.builder().bucket(properties.getMinioBucket()).build()
					);
				} else {
					System.out.println("> Bucket already exists.");
				}

				success = true;
			} catch (Exception e) {
				e.printStackTrace();
				System.out.println("> Minio Reconnect: " + properties.isMinioReconnectEnabled());
				if (properties.isMinioReconnectEnabled()) {
					Thread.sleep(5000);
				} else {
					success = true;
				}
			}
		}
		System.out.println("> Minio initialized!");
	}
}

@Setter
@Getter
@ConfigurationProperties(prefix = "knote")
class KnoteProperties {

	private String uploadDir = "/tmp/uploads/";
	private String minioHost = "localhost";
	private String minioBucket = "image-storage";
	private String minioAccessKey = "";
	private String minioSecretKey = "";
	private boolean minioUseSSL = false;
	private boolean minioReconnectEnabled = true;
}
